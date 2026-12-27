package stau.metro.hotspots;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.help.ThresholdTexts;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetricShortNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.profile.Side;
import stau.metro.thresholds.Severity;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.run.MetricsRun;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;


/**
 * Texts of the Summary tab. Values and limits are formatted like the cells of the results table.
 */
public final class HotSpotTexts {

    private HotSpotTexts() {
    }

    /**
     * The Explanation of a row of the Summary, whose first metric, the one that gives the row its place, is in words
     * ({@link MetricShortNames}): "Cyclomatic 25 > error 20 · NBD 4 > warning 3". Its cell shows
     * {@link ShortExplanation}.
     *
     * @param text        the Explanation
     * @param abbreviated the Explanation with every metric by its abbreviation, as {@link #explanation} gives it
     */
    public record Explanation(@NotNull @Nls String text, @NotNull @Nls String abbreviated) {

        /** @param entry the element of the row, with what it has inside */
        public static @NotNull Explanation of(@NotNull HotSpotEntry entry) {
            return switch (entry) {
                case HotSpotGroup group -> new Explanation(explanation(group, true), explanation(group, false));
                case HotSpotSection section -> new Explanation(explanation(section, true), explanation(section, false));
            };
        }

        /** @param method that of a row inside the one of its class */
        public static @NotNull Explanation of(@NotNull HotSpot method) {
            return new Explanation(explanation(method, true), explanation(method, false));
        }
    }

    /**
     * The crossings of the hot spot by the abbreviations of their metrics, each with its acceptance if it has one:
     * covered, or worse than accepted
     */
    public static @NotNull @Nls String explanation(@NotNull HotSpot hotSpot) {
        return explanation(hotSpot, false);
    }

    private static @Nls String explanation(HotSpot hotSpot, boolean firstInWords) {
        final List<Crossing> crossings = hotSpot.crossings();
        String text = "";
        for (int i = 0; i < crossings.size(); i++) {
            final Crossing crossing = crossings.get(i);
            final Metric metric = crossing.metric();
            final String part = withAcceptance(hotSpot, crossing, crossing(crossing,
                    firstInWords && i == 0 ? MetricShortNames.of(metric) : metric.getAbbreviation()));
            text = i == 0 ? part : MetroBundle.message("summary.joined", text, part);
        }
        return text;
    }

    /** "v(G) 25 > error 20 (accepted: reason)", "v(G) 31 > error 20 (accepted at 25)" or the plain crossing */
    public static @NotNull @Nls String crossing(@NotNull HotSpot hotSpot, @NotNull Crossing crossing) {
        return withAcceptance(hotSpot, crossing, crossing(crossing));
    }

    /**
     * The lines of the tooltip of an Explanation: each crossing of the hot spot by the full name of its metric
     * ({@link #namedCrossing}), with its acceptance if it has one, as {@link #crossing(HotSpot, Crossing)} says it.
     */
    public static @NotNull List<String> explanationLines(@NotNull HotSpot hotSpot) {
        return hotSpot.crossings().stream()
                .map(crossing -> withAcceptance(hotSpot, crossing, namedCrossing(crossing))).toList();
    }

    /** The same for a row of a group: after its crossings, the count of its methods; for a context row, methods(…) */
    public static @NotNull List<String> explanationLines(@NotNull HotSpotGroup group) {
        final HotSpot hotSpot = group.hotSpot();
        final List<String> lines = new ArrayList<>();
        if (hotSpot != null) {
            lines.addAll(explanationLines(hotSpot));
            if (!group.methods().isEmpty()) {
                lines.add(methodCount(group));
            }
        } else {
            lines.add(withErrors(methodCount(group), group.methods()));
        }
        if (group.itselfHidden()) {
            lines.add(MetroBundle.message("summary.group.itself.hidden"));
        }
        return lines;
    }

    /** The same for a row of the Summary grouped by package: what it has inside and its crossings, if any */
    public static @NotNull List<String> explanationLines(@NotNull HotSpotSection section) {
        final List<String> lines = new ArrayList<>(insideOf(section, insideCount(section)));
        if (section.hotSpot() != null) {
            lines.addAll(explanationLines(section.hotSpot()));
        }
        lines.addAll(modulesOf(section));
        return lines;
    }

    /** The crossing by the full name of its metric: "Cyclomatic Complexity 25, beyond the error threshold > 20" */
    public static @NotNull @Nls String namedCrossing(@NotNull Crossing crossing) {
        final Metric metric = crossing.metric();
        return MetroBundle.message(crossing.severity() == Severity.ERROR
                        ? "summary.crossing.named.error" : "summary.crossing.named.warning",
                metric.getDisplayName(), value(metric, crossing.value()), crossing.limit().side().operator(),
                ThresholdTexts.formatLimit(metric, crossing.limit().value()));
    }

    // The text of a crossing with its acceptance, if it has one: covered, with its reason, or worse than accepted
    private static @Nls String withAcceptance(HotSpot hotSpot, Crossing crossing, String text) {
        return withAcceptance(text, crossing, hotSpot.acceptanceOf(crossing));
    }

    /**
     * The text of a value beyond a threshold with its acceptance, if it has one: "(accepted: reason)" when it covers
     * the value, "(accepted at 25)" when the value is worse
     */
    public static @NotNull @Nls String withAcceptance(@NotNull @Nls String text, @NotNull Crossing crossing,
                                                      @Nullable Acceptance acceptance) {
        if (acceptance == null) {
            return text;
        }
        if (!Acceptances.covers(acceptance, crossing.value(), crossing.limit())) {
            return MetroBundle.message("summary.crossing.over.accepted", text,
                    value(crossing.metric(), acceptance.value()));
        }
        return acceptance.reason() == null ? MetroBundle.message("summary.crossing.accepted", text)
                : MetroBundle.message("summary.crossing.accepted.reason", text, acceptance.reason());
    }

    /** "methods beyond thresholds: 2 · errors: 1"; without the errors when there are none */
    public static @NotNull @Nls String methods(@NotNull List<HotSpot> methods) {
        return withErrors(MetroBundle.message("summary.group.methods", NumberTexts.formatCount(methods.size())),
                methods);
    }

    private static @Nls String withErrors(@Nls String count, List<HotSpot> hotSpots) {
        return joined(countAndErrors(count, hotSpots));
    }

    // The count and that of the errors, without it when there are none
    private static List<String> countAndErrors(@Nls String count, List<HotSpot> hotSpots) {
        final long errors = hotSpots.stream().filter(hotSpot -> hotSpot.severity() == Severity.ERROR).count();
        return errors == 0 ? List.of(count)
                : List.of(count, MetroBundle.message("summary.group.errors", NumberTexts.formatCount(errors)));
    }

    private static @Nls String joined(List<String> parts) {
        return parts.stream().reduce((first, second) -> MetroBundle.message("summary.joined", first, second)).orElse("");
    }

    /** What the Explanation of a class says of its methods, one by one: nothing, their count, or also their errors */
    static @NotNull List<String> countsOf(@NotNull HotSpotGroup group) {
        if (group.hotSpot() != null) {
            return group.methods().isEmpty() ? List.of() : List.of(methodCount(group));
        }
        final List<String> counts = new ArrayList<>(countAndErrors(methodCount(group), group.methods()));
        if (group.itselfHidden()) {
            counts.add(MetroBundle.message("summary.group.itself.hidden"));
        }
        return counts;
    }

    /** The counts that the Explanation of a package or a module starts with, one by one: "inside: 12", "errors: 3" */
    static @NotNull List<String> countsOf(@NotNull HotSpotSection section) {
        final int shown = section.inside().size();
        return shown == 0 && section.hidden() == 0 ? List.of() : countAndErrors(section.hidden() == 0
                ? MetroBundle.message("summary.section.inside.short", NumberTexts.formatCount(shown))
                : MetroBundle.message("summary.section.inside.shown.short", NumberTexts.formatCount(shown),
                NumberTexts.formatCount(shown + section.hidden())), section.inside());
    }

    /** The crossings of the element and, with methods, their count; for a context row, methods(…) alone */
    public static @NotNull @Nls String explanation(@NotNull HotSpotGroup group) {
        return explanation(group, false);
    }

    private static @Nls String explanation(HotSpotGroup group, boolean firstInWords) {
        final List<String> parts = new ArrayList<>();
        if (group.hotSpot() != null) {
            parts.add(explanation(group.hotSpot(), firstInWords));
        }
        parts.addAll(countsOf(group));
        return joined(parts);
    }

    // What a package or a module has inside and its crossings, if it has any: "inside: 12 · errors: 3 · CycDeps 15 >
    // error 0". The counts come first and in few words: they are what the row is there for, and a narrow column cuts the
    // end
    private static @Nls String explanation(HotSpotSection section, boolean firstInWords) {
        final List<String> parts = new ArrayList<>(countsOf(section));
        if (section.hotSpot() != null) {
            parts.add(explanation(section.hotSpot(), firstInWords));
        }
        parts.addAll(modulesOf(section));
        return joined(parts);
    }

    // The modules of a package that is not under one of them because several have it, or nothing
    static @NotNull List<String> modulesOf(@NotNull HotSpotSection section) {
        return section.modules().isEmpty() ? List.of()
                : List.of(MetroBundle.message("summary.section.modules", String.join(", ", section.modules())));
    }

    // The count with its errors, or nothing for a package without hot spots inside
    private static List<String> insideOf(HotSpotSection section, @Nls String count) {
        final List<HotSpot> inside = section.inside();
        return inside.isEmpty() && section.hidden() == 0 ? List.of() : List.of(withErrors(count, inside));
    }

    // "hot spots inside: 12", or "hot spots shown: 12 of 40" when the filters hide some
    private static @Nls String insideCount(HotSpotSection section) {
        final int shown = section.inside().size();
        return section.hidden() == 0
                ? MetroBundle.message("summary.section.inside", NumberTexts.formatCount(shown))
                : MetroBundle.message("summary.section.inside.shown", NumberTexts.formatCount(shown),
                NumberTexts.formatCount(shown + section.hidden()));
    }

    /** "p.Util, collapsed, methods beyond thresholds: 2" */
    public static @NotNull @Nls String groupName(@NotNull String name, boolean expanded, @NotNull HotSpotEntry entry) {
        return MetroBundle.message(expanded ? "summary.group.expanded" : "summary.group.collapsed", name,
                switch (entry) {
                    case HotSpotGroup group -> methodCount(group);
                    case HotSpotSection section -> withErrors(insideCount(section), section.inside());
                });
    }

    /** "In gray, that of its worst method, sign(): v(G) 25 > error 20", for a class that shows the value of a method */
    public static @NotNull @Nls String ofWorstMethod(@NotNull String method, @NotNull String meaning) {
        return MetroBundle.message("summary.group.of.worst.method", method, meaning);
    }

    /** "Error in its method sign()", for a class that shows the severity of a method */
    public static @NotNull @Nls String ofMethod(@NotNull String severity, @NotNull String method) {
        return MetroBundle.message("summary.group.severity.of.method", severity, method);
    }

    /** "In gray, that of the worst inside, Order: WMC 61 > error 47", for a package or a module that shows it */
    public static @NotNull @Nls String ofWorstInside(@NotNull String element, @NotNull String meaning) {
        return MetroBundle.message("summary.section.of.worst", element, meaning);
    }

    /** "Error in Order", for a package or a module that shows the severity of an element inside */
    public static @NotNull @Nls String ofInside(@NotNull String severity, @NotNull String element) {
        return MetroBundle.message("summary.section.severity.of", severity, element);
    }

    // Those shown, and of how many when the filters hide some
    private static @Nls String methodCount(HotSpotGroup group) {
        final int shown = group.methods().size();
        return group.hiddenMethods() == 0
                ? MetroBundle.message("summary.group.methods", NumberTexts.formatCount(shown))
                : MetroBundle.message("summary.group.methods.shown", NumberTexts.formatCount(shown),
                NumberTexts.formatCount(shown + group.hiddenMethods()));
    }

    /** "v(G) 25 > error 20" */
    public static @NotNull @Nls String crossing(@NotNull Crossing crossing) {
        return crossing(crossing, crossing.metric().getAbbreviation());
    }

    private static @Nls String crossing(Crossing crossing, @Nls String name) {
        final Metric metric = crossing.metric();
        return MetroBundle.message(crossing.severity() == Severity.ERROR
                        ? "summary.crossing.error" : "summary.crossing.warning",
                name, value(metric, crossing.value()), crossing.limit().side().operator(),
                ThresholdTexts.formatLimit(metric, crossing.limit().value()));
    }

    /**
     * The crossing beside an icon, which already says that severity: "Cyclomatic 25 > 20" when it is that of the
     * crossing, and "RFC 93 > warning 50" beside that of an error
     *
     * @param icon the severity of the icon
     * @param name the name of the metric, in words or its abbreviation
     */
    static @NotNull @Nls String crossingBeside(@NotNull Severity icon, @NotNull Crossing crossing,
                                               @NotNull @Nls String name) {
        final Metric metric = crossing.metric();
        return crossing.severity() != icon ? crossing(crossing, name)
                : MetroBundle.message("summary.crossing.plain", name, value(metric, crossing.value()),
                crossing.limit().side().operator(), ThresholdTexts.formatLimit(metric, crossing.limit().value()));
    }

    /** "in a method: Cyclomatic 25 > 20", for the row of a class that starts with the value of a method */
    static @NotNull @Nls String inMethod(@NotNull @Nls String value) {
        return MetroBundle.message("summary.group.in.method", value);
    }

    /** "In its method sign(): Cyclomatic Complexity 25, beyond the error threshold > 20" */
    public static @NotNull @Nls String inMethod(@NotNull String method, @NotNull @Nls String value) {
        return MetroBundle.message("summary.group.in.its.method", method, value);
    }

    /**
     * "+50%" above a limit, "-75%" below one; the plain distance for a limit of 0, which has no percentage, with words
     * that tell it from one ("3 over 0"); "∞" for an infinite value
     */
    public static @NotNull @Nls String excess(@NotNull Crossing crossing) {
        final double excess = crossing.excess();
        if (Double.isInfinite(excess)) {
            return MetroBundle.message("summary.infinity");
        }
        final boolean above = crossing.limit().side() == Side.ABOVE;
        final String size = NumberTexts.format(Math.abs(excess), crossing.isRelative());
        if (!crossing.isRelative()) {
            return MetroBundle.message(above ? "summary.excess.over.zero" : "summary.excess.under.zero", size);
        }
        return (above ? "+" : "-") + size;
    }

    public static @NotNull @Nls String globalLine(@NotNull HotSpotReport report) {
        return withAccepted(globalCounts(report), report);
    }

    /** The global line without the count of the accepted elements ({@link #accepted}), a link in the Summary */
    public static @NotNull @Nls String globalCounts(@NotNull HotSpotReport report) {
        final String hotSpots = NumberTexts.formatCount(report.hotSpots().size());
        final String elements = NumberTexts.formatCount(report.elementCount());
        final String errors = NumberTexts.formatCount(report.errorCount());
        final String line = MetroBundle.message("summary.global", hotSpots, elements, errors);
        return withResolved(line, report, report.hasSnapshot());
    }

    /**
     * @return what the Summary says when it has no hot spots to list: none beyond the thresholds, no thresholds in
     * the profile, or thresholds whose metrics were not calculated or got no values
     */
    public static @NotNull @Nls String emptySummary(@NotNull HotSpotReport report) {
        if (report.hasThresholds()) {
            return noHotSpots(report);
        }
        if (!report.profileHasThresholds()) {
            return noThresholds(report);
        }
        return report.needsRecalculation() ? notCalculated(report) : notMeasured(report);
    }

    public static @NotNull @Nls String noHotSpots(@NotNull HotSpotReport report) {
        final String elements = NumberTexts.formatCount(report.elementCount());
        final String line = MetroBundle.message(report.hidesAccepted() ? "summary.no.new.hot.spots"
                : "summary.no.hot.spots", elements);
        return withAccepted(withResolved(line, report, report.hasSnapshot() && report.resolvedCount() > 0), report);
    }

    private static String withAccepted(String line, HotSpotReport report) {
        final String accepted = accepted(report);
        return accepted == null ? line : MetroBundle.message("summary.joined", line, accepted);
    }

    /**
     * @return the count of the elements whose every value beyond a threshold is accepted, "accepted, hidden: 3" or,
     * when the report has them, "accepted: 3"; null when there are none
     */
    public static @Nullable @Nls String accepted(@NotNull HotSpotReport report) {
        return report.acceptedCount() == 0 ? null : MetroBundle.message(
                report.acceptedShown() ? "summary.accepted.shown" : "summary.accepted.hidden",
                NumberTexts.formatCount(report.acceptedCount()));
    }

    /** "Error" or "Warning", with "(accepted)" when acceptances cover every value of the hot spot beyond a threshold */
    public static @NotNull @Nls String severity(@NotNull HotSpot hotSpot) {
        final String severity = severity(hotSpot.severity());
        return hotSpot.isAccepted() ? MetroBundle.message("summary.crossing.accepted", severity) : severity;
    }

    /** "Error" or "Warning" */
    public static @NotNull @Nls String severity(@NotNull Severity severity) {
        return MetroBundle.message(severity == Severity.ERROR ? "summary.severity.error" : "summary.severity.warning");
    }

    public static @NotNull @Nls String noThresholds(@NotNull HotSpotReport report) {
        return MetroBundle.message("summary.no.thresholds");
    }

    public static @NotNull @Nls String notMeasured(@NotNull HotSpotReport report) {
        final String elements = NumberTexts.formatCount(report.elementCount());
        return MetroBundle.message("summary.not.measured", elements);
    }

    public static @NotNull @Nls String notCalculated(@NotNull HotSpotReport report) {
        final String elements = NumberTexts.formatCount(report.elementCount());
        return MetroBundle.message("summary.not.calculated", elements);
    }

    private static String withResolved(String line, HotSpotReport report, boolean show) {
        return show
                ? MetroBundle.message("summary.joined", line, MetroBundle.message(
                "summary.resolved", NumberTexts.formatCount(report.resolvedCount())))
                : line;
    }

    /**
     * The lines that name the metrics that failed or were partial in the run and, when one is compared, in the
     * snapshot: those of the run first, the failed before the partial. Empty when there are none.
     */
    public static @NotNull List<String> incompleteMetrics(@NotNull MetricsRun run, @Nullable MetricsRun snapshot) {
        final List<String> lines = new ArrayList<>(4);
        addNames(lines, "summary.failed.metrics", run.getFailedMetrics());
        addNames(lines, "summary.partial.metrics", run.getPartialMetrics());
        if (snapshot != null) {
            addNames(lines, "summary.snapshot.failed.metrics", snapshot.getFailedMetrics());
            addNames(lines, "summary.snapshot.partial.metrics", snapshot.getPartialMetrics());
        }
        return lines;
    }

    private static void addNames(List<String> lines, String key, Collection<Metric> metrics) {
        if (!metrics.isEmpty()) {
            lines.add(MetroBundle.message(key,
                    metrics.stream().map(Metric::getDisplayName).sorted().collect(Collectors.joining(", "))));
        }
    }

    public static @NotNull @Nls String change(@NotNull Change change) {
        return switch (change) {
            case NONE -> "";
            case NEW -> MetroBundle.message("summary.change.new");
            case WORSE -> MetroBundle.message("summary.change.worse");
        };
    }

    public static @NotNull @Nls String level(@NotNull MetricLevel level) {
        return LevelNames.shortName(level);
    }

    /** "25", "18.00%", "∞" */
    public static @NotNull @Nls String value(@NotNull Metric metric, double value) {
        if (Double.isInfinite(value)) {
            return MetroBundle.message(value > 0 ? "summary.infinity" : "summary.minus.infinity");
        }
        return MetricValueFormat.formatInText(metric, value);
    }
}
