package stau.metro.export;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.MetricLevel;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotFinder;
import stau.metro.hotspots.HotSpotGroup;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.help.ThresholdTexts;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.run.ElementNames;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.thresholds.Severity;

import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/// What the parts of an HTML report share: the run with its hot spots, the rows of each level in the order of their
/// table, the anchors that link one part to another, and the pieces of markup that more than one part writes.
@NonNls
final class HtmlReport {

    private static final String MARK_WARNING = "▲";
    private static final String MARK_ERROR = "✖";

    // The rows of a level: the key of each element, by the name that it is shown with
    private record Rows(List<String> keys, Map<String, String> names, Map<String, Integer> positions) {
    }

    final @NotNull MetricsRun run;
    final @NotNull MetricsProfile profile;
    final @NotNull ExportContent content;
    final @NotNull Acceptances acceptances;
    final @NotNull ChangeFrequency frequency;
    final @NotNull HotSpotReport hotSpots;
    final @NotNull List<HotSpotGroup> groups;
    private final Map<MetricLevel, Map<String, Severity>> severities = new EnumMap<>(MetricLevel.class);
    private final Map<MetricLevel, Rows> rows = new EnumMap<>(MetricLevel.class);

    HtmlReport(final @NotNull MetricsRun run, final @NotNull MetricsProfile profile,
               final @NotNull ExportContent content, final @NotNull Acceptances acceptances,
               final @NotNull ChangeFrequency frequency) {
        this.run = run;
        this.profile = profile;
        this.content = content;
        this.acceptances = acceptances;
        this.frequency = frequency;
        hotSpots = HotSpotFinder.find(run, null, profile, acceptances, false);
        groups = HotSpotGroups.group(hotSpots.hotSpots(), HotSpotGroups.typesOf(run));
        for (HotSpot hotSpot : hotSpots.hotSpots()) {
            severities.computeIfAbsent(hotSpot.level(), level -> new HashMap<>())
                    .put(hotSpot.element(), hotSpot.severity());
        }
    }

    /// The levels with values, from the methods to the project.
    @NotNull List<MetricLevel> levels() {
        return Arrays.stream(MetricLevel.values()).filter(level -> run.getResults(level).getMetrics().length > 0)
                .toList();
    }

    /// Whether the report has the table of the level, so that a link can go to it.
    boolean hasTable(final @NotNull MetricLevel level) {
        return content.hasTables() && run.getResults(level).getMetrics().length > 0;
    }

    /// The keys of the elements of the level, in the order of their table: that of their names, with the numbers inside
    /// them read as numbers.
    @NotNull List<String> keysOf(final @NotNull MetricLevel level) {
        return rowsOf(level).keys();
    }

    @NotNull String nameOf(final @NotNull MetricLevel level, final @NotNull String key) {
        return rowsOf(level).names().getOrDefault(key, key);
    }

    private Rows rowsOf(final MetricLevel level) {
        return rows.computeIfAbsent(level, this::sort);
    }

    private Rows sort(final MetricLevel level) {
        final MetricsResult results = run.getResults(level);
        final Map<String, String> names = new HashMap<>();
        for (String key : results.getMeasuredObjects()) {
            names.put(key, ElementNames.of(level, results, null, key));
        }
        final List<String> keys = Arrays.stream(results.getMeasuredObjects())
                .sorted(Comparator.<String, String>comparing(names::get, StringUtil::naturalCompare)
                        .thenComparing(Comparator.naturalOrder())).toList();
        final Map<String, Integer> positions = new HashMap<>();
        for (int i = 0; i < keys.size(); i++) {
            positions.put(keys.get(i), i + 1);
        }
        return new Rows(keys, names, positions);
    }

    /// The severity of the element as a hot spot; `NONE` when it is not one: it is within its thresholds, or the
    /// project accepts its values beyond them.
    @NotNull Severity severityOf(final @NotNull MetricLevel level, final @NotNull String key) {
        return severities.getOrDefault(level, Map.of()).getOrDefault(key, Severity.NONE);
    }

    /// Whether another part of the report links to the row of the element: the Summary to those of the hot spots and
    /// their classes, and the map to those of the classes and interfaces.
    boolean isLinked(final @NotNull MetricLevel level, final @NotNull String key) {
        return !content.isOfShownRows()
                && (level == MetricLevel.CLASS || level == MetricLevel.INTERFACE || severityOf(level, key).isProblem());
    }

    /// The id of the section of a level: `level-method`, `level-filetype`.
    static @NotNull String anchor(final @NotNull MetricLevel level) {
        return "level-" + level.exportName().toLowerCase(Locale.ROOT);
    }

    /// The id of the row of an element in the table of its level: `method-12`, by its position, as a name could have any
    /// character.
    @NotNull String rowAnchor(final @NotNull MetricLevel level, final @NotNull String key) {
        return level.exportName().toLowerCase(Locale.ROOT) + '-' + rowsOf(level).positions().get(key);
    }

    static @NotNull String text(final @NotNull String key, final Object... parameters) {
        return HtmlExporter.escape(MetroBundle.message(key, parameters));
    }

    static @NotNull String cssClass(final @NotNull Severity severity) {
        return switch (severity) {
            case WARNING -> "warning";
            case ERROR -> "error";
            case NONE, OK -> "";
        };
    }

    static @NotNull String symbol(final @NotNull Severity severity) {
        return severity == Severity.ERROR ? MARK_ERROR : MARK_WARNING;
    }

    /// The symbol of a severity, hidden from screen readers: a text beside it says the same.
    static @NotNull String mark(final @NotNull Severity severity) {
        return "<span class=\"mark\" aria-hidden=\"true\">" + symbol(severity) + "</span> ";
    }

    /// The explanation of a value beyond a threshold in words, for who does not know the abbreviations: "Cyclomatic
    /// Complexity 25 (error above 20)", with its acceptance if it has one.
    static @NotNull String inWords(final @NotNull Crossing crossing, final @Nullable Acceptance acceptance) {
        final boolean error = crossing.severity() == Severity.ERROR;
        final boolean above = crossing.limit().side() == Side.ABOVE;
        final String key = error ? above ? "html.crossing.error.above" : "html.crossing.error.below"
                : above ? "html.crossing.warning.above" : "html.crossing.warning.below";
        return HotSpotTexts.withAcceptance(MetroBundle.message(key, crossing.metric().getDisplayName(),
                MetricValueFormat.formatInText(crossing.metric(), crossing.value()),
                ThresholdTexts.formatLimit(crossing.metric(), crossing.limit().value())), crossing, acceptance);
    }
}
