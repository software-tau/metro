package stau.metro.ui.results;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.frequency.ChangeFrequencyCounter;
import stau.metro.frequency.CommitCounts;
import stau.metro.frequency.FrequencyTexts;
import stau.metro.help.ThresholdTexts;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotGroup;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.ThresholdLevel;
import stau.metro.run.ElementFiles;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.ThresholdResolver;
import stau.metro.ui.map.MapColorChoice;
import stau.metro.ui.map.MapColoring;
import stau.metro.ui.map.MapElement;
import stau.metro.ui.map.MapException;
import stau.metro.ui.map.MapFill;
import stau.metro.ui.map.MapLegend;
import stau.metro.ui.map.MapScale;
import stau.metro.ui.map.MapSource;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.DoubleFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/// What the Map tab draws of the results shown: the hot spots of the Summary, their priority, the commits of each file,
/// and each metric of the methods, the classes and the interfaces.
///
/// By hot spots, priority and commits the map has the classes and the interfaces, each with the worst of what it and
/// its methods have, as the rows of the Summary. The methods outside them, as the functions of a Kotlin file, are there
/// on their own, so that none of their hot spots is missing.
///
/// @param report       the hot spots shown in the Summary, which follow its option about the accepted ones
/// @param grouped      the same with the methods under their class
/// @param acceptances  the acceptances of the project
/// @param frequency    the commits of the hot spots, none until they are counted
/// @param commitsSince the day to count the commits of the files from; null when they are not counted
record ResultsMap(@NotNull Project project, @NotNull MetricsRun run, @NotNull MetricsProfile profile,
                  @NotNull HotSpotReport report, @NotNull List<HotSpotGroup> grouped,
                  @NotNull Acceptances acceptances, @NotNull ChangeFrequency frequency,
                  @Nullable LocalDate commitsSince) implements MapSource {

    static final @NonNls String HOT_SPOTS = "hot-spots";
    static final @NonNls String PRIORITY = "priority";
    static final @NonNls String COMMITS = "commits";
    /// The levels whose elements have code, in the order of the tabs
    static final List<MetricLevel> LEVELS = List.of(MetricLevel.METHOD, MetricLevel.CLASS, MetricLevel.INTERFACE);

    // The elements read in one read action
    private static final int BATCH = 500;

    @Override
    public @NotNull List<MapColorChoice> choices() {
        if (LEVELS.stream().noneMatch(level -> run.getResults(level).getMeasuredObjects().length > 0)) {
            return List.of();
        }
        final List<MapColorChoice> choices = new ArrayList<>();
        if (report.hasThresholds()) {
            choices.add(new MapColorChoice(HOT_SPOTS, MetroBundle.message("map.color.hot-spots"), null));
        }
        if (!frequency.isEmpty()) {
            choices.add(new MapColorChoice(PRIORITY, MetroBundle.message("summary.column.priority"), null));
        }
        if (commitsSince != null) {
            choices.add(new MapColorChoice(COMMITS, MetroBundle.message("summary.column.commits"), null));
        }
        for (MetricLevel level : LEVELS) {
            Arrays.stream(run.getResults(level).getMetrics())
                    .sorted(Comparator.comparing(Metric::getDisplayName, String.CASE_INSENSITIVE_ORDER))
                    .forEach(metric -> choices.add(new MapColorChoice(metric.getId(), titleOf(metric),
                            LevelNames.tabName(level))));
        }
        return List.copyOf(choices);
    }

    private static @Nls String titleOf(Metric metric) {
        return MetroBundle.message("charts.axis.metric", metric.getDisplayName(), metric.getAbbreviation());
    }

    @Override
    public @Nullable SmartPsiElementPointer<?> pointerOf(@NotNull MapElement element) {
        return run.getResults(element.level()).getElementPointerForMeasuredObject(element.name());
    }

    @Override
    public @NotNull MapColoring coloring(@NotNull MapColorChoice choice) throws MapException {
        return switch (choice.id()) {
            case HOT_SPOTS -> byHotSpots(choice);
            case PRIORITY -> byPriority(choice);
            case COMMITS -> byCommits(choice);
            default -> byMetric(choice, metricOf(choice.id()));
        };
    }

    private Metric metricOf(String id) {
        return LEVELS.stream().flatMap(level -> Arrays.stream(run.getResults(level).getMetrics()))
                .filter(metric -> metric.getId().equals(id)).findFirst().orElseThrow();
    }

    /// The classes and the interfaces, and the methods that are in none of them
    ///
    /// @param title what they are, in plural
    private record Types(@NotNull Collection<MapElement> elements, boolean byFile, @NotNull @Nls String title) {
    }

    private Types types() {
        final Map<String, MetricLevel> types = HotSpotGroups.typesOf(run);
        final List<MapElement> elements = new ArrayList<>();
        types.forEach((name, level) -> elements.add(new MapElement(level, name)));
        for (String method : run.getResults(MetricLevel.METHOD).getMeasuredObjects()) {
            ProgressManager.checkCanceled();
            if (HotSpotGroups.ownerOf(method, types.keySet()) == null) {
                elements.add(new MapElement(MetricLevel.METHOD, method));
            }
        }
        final String title = types.isEmpty() ? LevelNames.tabName(MetricLevel.METHOD)
                : MetroBundle.message(elements.size() == types.size()
                        ? "map.elements.types" : "map.elements.types.functions");
        return new Types(elements, types.isEmpty(), title);
    }

    // The rows of the Summary that the map can have, by their element
    private Map<MapElement, HotSpotGroup> groups() {
        return grouped.stream().filter(group -> !group.level().isAggregate())
                .collect(Collectors.toMap(group -> new MapElement(group.level(), group.element()), group -> group));
    }

    // The hot spots of a row, its own and those of its methods
    private static Stream<HotSpot> hotSpotsOf(HotSpotGroup group) {
        return Stream.concat(Stream.ofNullable(group.hotSpot()), group.methods().stream());
    }

    private static HotSpot worstOf(HotSpotGroup group) {
        return hotSpotsOf(group).min(HotSpot.WORST_FIRST).orElseThrow();
    }

    private MapColoring byHotSpots(MapColorChoice choice) {
        final Types types = types();
        final Map<MapElement, HotSpotGroup> groups = groups();
        final Map<MapElement, MapFill> fills = new HashMap<>();
        for (MapElement element : types.elements()) {
            final HotSpotGroup group = groups.get(element);
            fills.put(element, group == null ? MapFill.INSIDE : fillOf(worstOf(group).severity()));
        }
        final MapLegend legend = new MapLegend(null, List.of(
                new MapLegend.Entry(MapFill.INSIDE, MetroBundle.message("map.legend.no.hot.spots"), null),
                new MapLegend.Entry(MapFill.WARNING, HotSpotTexts.severity(Severity.WARNING), null),
                new MapLegend.Entry(MapFill.ERROR, HotSpotTexts.severity(Severity.ERROR), null)));
        return new MapColoring(choice.title(), types.title(), types.byFile(), fills, legend,
                element -> groups.containsKey(element) ? valueOf(worstOf(groups.get(element))) : null,
                element -> hotSpotLines(groups.get(element)), aggregates());
    }

    // "v(G) 25", the worst of the values beyond a threshold
    private static @Nls String valueOf(HotSpot hotSpot) {
        final Crossing worst = hotSpot.mostExceeded();
        return MetroBundle.message("map.value.of", worst.metric().getAbbreviation(),
                HotSpotTexts.value(worst.metric(), worst.value()));
    }

    // What the row of the Summary says of the element, and its worst method
    private static List<String> hotSpotLines(@Nullable HotSpotGroup group) {
        if (group == null) {
            return List.of(MetroBundle.message("map.legend.no.hot.spots"));
        }
        final List<String> lines = new ArrayList<>();
        lines.add(HotSpotTexts.explanation(group));
        if (!group.methods().isEmpty()) {
            final HotSpot worst = group.methods().getFirst();
            lines.add(MetroBundle.message("map.tip.worst.method",
                    HotSpotGroups.nameIn(worst.element(), group.element()),
                    HotSpotTexts.crossing(worst, worst.mostExceeded())));
        }
        return lines;
    }

    // The hot spots that are not rectangles: the packages are the groups of the map, and a module has no place in it
    private @Nullable @Nls String aggregates() {
        final long count = report.hotSpots().stream().filter(hotSpot -> hotSpot.level().isAggregate()).count();
        return count == 0 ? null : MetroBundle.message("map.hot.spots.elsewhere", count,
                NumberTexts.formatCount(count));
    }

    private MapColoring byPriority(MapColorChoice choice) {
        final Types types = types();
        final Map<MapElement, HotSpotGroup> groups = groups();
        final Map<MapElement, Double> values = new HashMap<>();
        for (MapElement element : types.elements()) {
            final HotSpotGroup group = groups.get(element);
            values.put(element, group == null ? null : hotSpotsOf(group).map(frequency::priorityOf)
                    .filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null));
        }
        final MapScale scale = MapScale.of(values, FrequencyTexts::priority);
        return new MapColoring(choice.title(), types.title(), types.byFile(), scale.fills(),
                legend(scale, MetroBundle.message("map.legend.no.priority")),
                element -> values.get(element) == null ? null : FrequencyTexts.priority(values.get(element)),
                element -> priorityLines(groups.get(element), values.get(element)), aggregates());
    }

    private List<String> priorityLines(@Nullable HotSpotGroup group, @Nullable Double priority) {
        if (group == null) {
            return List.of(MetroBundle.message("map.legend.no.hot.spots"));
        }
        if (priority == null) {
            return List.of(MetroBundle.message("map.tip.not.counted"));
        }
        final HotSpot first = hotSpotsOf(group).filter(hotSpot -> priority.equals(frequency.priorityOf(hotSpot)))
                .findFirst().orElseThrow();
        return Stream.of(MetroBundle.message("map.tip.priority", FrequencyTexts.priority(priority)),
                FrequencyTexts.priorityOf(first, frequency)).filter(Objects::nonNull).toList();
    }

    private MapColoring byCommits(MapColorChoice choice) throws MapException {
        final Types types = types();
        final Map<MapElement, VirtualFile> files = filesOf(List.copyOf(types.elements()));
        final CommitCounts counts = ChangeFrequencyCounter.count(project, new HashSet<>(files.values()),
                Objects.requireNonNull(commitsSince));
        if (counts.commits().isEmpty()) {
            throw new MapException(counts.problems().isEmpty() ? MetroBundle.message("map.no.commits")
                    : String.join(" ", counts.problems()));
        }
        final Map<MapElement, Double> values = new HashMap<>();
        for (MapElement element : types.elements()) {
            final VirtualFile file = files.get(element);
            final Integer count = file == null ? null : counts.commits().get(file);
            values.put(element, count == null ? null : count.doubleValue());
        }
        final MapScale scale = MapScale.of(values, NumberTexts::formatCount);
        final String since = FrequencyTexts.day(commitsSince);
        return new MapColoring(choice.title(), types.title(), types.byFile(), scale.fills(),
                legend(scale, MetroBundle.message("map.legend.not.counted")),
                element -> values.get(element) == null ? null : NumberTexts.formatCount(values.get(element)),
                element -> List.of(values.get(element) == null ? MetroBundle.message("map.tip.not.counted")
                        : MetroBundle.message("map.tip.commits", since,
                                NumberTexts.formatCount(values.get(element)))),
                counts.problems().isEmpty() ? null : String.join(" ", counts.problems()));
    }

    private Map<MapElement, VirtualFile> filesOf(List<MapElement> elements) {
        final Map<MapElement, VirtualFile> files = new HashMap<>();
        for (int from = 0; from < elements.size(); from += BATCH) {
            ProgressManager.checkCanceled();
            final List<MapElement> batch = elements.subList(from, Math.min(elements.size(), from + BATCH));
            files.putAll(ReadAction.nonBlocking(() -> {
                final Map<MapElement, VirtualFile> found = new HashMap<>();
                for (MapElement element : batch) {
                    final VirtualFile file = ElementFiles.fileOf(pointerOf(element));
                    if (file != null) {
                        found.put(element, file);
                    }
                }
                return found;
            }).expireWith(project).executeSynchronously());
        }
        return files;
    }

    private MapColoring byMetric(MapColorChoice choice, Metric metric) {
        final MetricLevel level = metric.getLevel();
        final MetricsResult results = run.getResults(level);
        final MetricInstance instance = profile.getMetricInstance(metric);
        final List<Limit> limits = ThresholdResolver.effectiveLimits(
                instance == null ? new MetricInstance(metric) : instance);
        final Map<MapElement, Double> values = new LinkedHashMap<>();
        for (String name : results.getMeasuredObjects()) {
            values.put(new MapElement(level, name), results.getValueForMetric(metric, name));
        }
        final DoubleFunction<String> format = value -> HotSpotTexts.value(metric, value);
        final Map<MapElement, MapFill> fills;
        final MapLegend legend;
        if (limits.isEmpty()) {
            final MapScale scale = MapScale.of(values, format);
            fills = scale.fills();
            legend = legend(scale, MetroBundle.message("map.legend.no.value"));
        } else {
            fills = zones(values, limits);
            legend = legend(metric, limits, fills.values());
        }
        final Acceptances accepted = acceptances.withKeysOf(run, profile);
        return new MapColoring(choice.title(), LevelNames.tabName(level), level == MetricLevel.METHOD, fills, legend,
                element -> values.get(element) == null ? null : format.apply(values.get(element)),
                element -> List.of(MetroBundle.message("map.tip.value", metric.getAbbreviation(),
                        valueLine(metric, element, values.get(element), limits, accepted))), null);
    }

    private static @Nls String valueLine(Metric metric, MapElement element, @Nullable Double value,
                                         List<Limit> limits, Acceptances acceptances) {
        if (value == null) {
            return MetroBundle.message("map.tip.no.value");
        }
        if (Double.isInfinite(value)) {
            return HotSpotTexts.value(metric, value);
        }
        final Assessment assessment = ThresholdResolver.assess(limits, value);
        final String line = ThresholdTexts.valueLine(metric, value, assessment);
        final Limit crossed = assessment.crossed();
        return crossed == null ? line : HotSpotTexts.withAcceptance(line,
                new Crossing(metric, value, crossed, assessment.severity(), Crossing.excess(value, crossed)),
                acceptances.get(metric, element.name()));
    }

    private static Map<MapElement, MapFill> zones(Map<MapElement, Double> values, List<Limit> limits) {
        final Map<MapElement, MapFill> fills = new HashMap<>();
        values.forEach((element, value) -> fills.put(element, value == null ? MapFill.NO_VALUE
                : fillOf(ThresholdResolver.assess(limits, value).severity())));
        return fills;
    }

    private static MapFill fillOf(Severity severity) {
        return switch (severity) {
            case WARNING -> MapFill.WARNING;
            case ERROR -> MapFill.ERROR;
            case OK, NONE -> MapFill.INSIDE;
        };
    }

    private static MapLegend legend(MapScale scale, @Nls String noValue) {
        return new MapLegend(scale.legend(), scale.fills().containsValue(MapFill.NO_VALUE)
                ? List.of(new MapLegend.Entry(MapFill.NO_VALUE, noValue, null)) : List.of());
    }

    // "OK", "Warning > 10", "Error > 20": the zones with the limits they start at
    private static MapLegend legend(Metric metric, List<Limit> limits, Collection<MapFill> used) {
        final List<MapLegend.Entry> entries = new ArrayList<>(4);
        entries.add(entry(MapFill.INSIDE, MetroBundle.message("charts.zone.ok"), used));
        addZone(entries, MapFill.WARNING, "charts.zone.warning", metric, limits, ThresholdLevel.WARNING, used);
        addZone(entries, MapFill.ERROR, "charts.zone.error", metric, limits, ThresholdLevel.ERROR, used);
        if (used.contains(MapFill.NO_VALUE)) {
            entries.add(entry(MapFill.NO_VALUE, MetroBundle.message("map.legend.no.value"), used));
        }
        return new MapLegend(null, entries);
    }

    private static void addZone(List<MapLegend.Entry> entries, MapFill fill, @NonNls String nameKey, Metric metric,
                                List<Limit> limits, ThresholdLevel level, Collection<MapFill> used) {
        final String of = limits.stream().filter(limit -> limit.level() == level)
                .map(limit -> limit.side().operator() + " " + ThresholdTexts.formatLimit(metric, limit.value()))
                .collect(Collectors.joining(", "));
        if (!of.isEmpty()) {
            entries.add(entry(fill, MetroBundle.message("map.legend.zone", MetroBundle.message(nameKey), of), used));
        }
    }

    private static MapLegend.Entry entry(MapFill fill, @Nls String text, Collection<MapFill> used) {
        return new MapLegend.Entry(fill, text, MetroBundle.message("map.legend.count",
                NumberTexts.formatCount(used.stream().filter(fill::equals).count())));
    }
}
