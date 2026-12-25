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

    /** The crossings of the hot spot, each with its acceptance if it has one: covered, or worse than accepted */
    public static @NotNull @Nls String explanation(@NotNull HotSpot hotSpot) {
        return hotSpot.crossings().stream().map(crossing -> crossing(hotSpot, crossing))
                .reduce((first, second) -> MetroBundle.message("summary.joined", first, second))
                .orElse("");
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
        if (hotSpot == null) {
            return List.of(methods(group.methods()));
        }
        final List<String> lines = new ArrayList<>(explanationLines(hotSpot));
        if (!group.methods().isEmpty()) {
            lines.add(methodCount(group.methods()));
        }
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
        final String count = methodCount(methods);
        final long errors = methods.stream().filter(method -> method.severity() == Severity.ERROR).count();
        return errors == 0 ? count : MetroBundle.message("summary.joined", count,
                MetroBundle.message("summary.group.errors", NumberTexts.formatCount(errors)));
    }

    /** The crossings of the element and, with methods, their count; for a context row, methods(…) alone */
    public static @NotNull @Nls String explanation(@NotNull HotSpotGroup group) {
        final HotSpot hotSpot = group.hotSpot();
        if (hotSpot == null) {
            return methods(group.methods());
        }
        final String crossings = explanation(hotSpot);
        return group.methods().isEmpty()
                ? crossings : MetroBundle.message("summary.joined", crossings, methodCount(group.methods()));
    }

    /** "p.Util, collapsed, methods beyond thresholds: 2" */
    public static @NotNull @Nls String groupName(@NotNull String name, boolean expanded, int methods) {
        return MetroBundle.message(expanded ? "summary.group.expanded" : "summary.group.collapsed", name,
                MetroBundle.message("summary.group.methods", NumberTexts.formatCount(methods)));
    }

    /** "In gray, that of its worst method, sign(): v(G) 25 > error 20", for a class that shows the value of a method */
    public static @NotNull @Nls String ofWorstMethod(@NotNull String method, @NotNull String meaning) {
        return MetroBundle.message("summary.group.of.worst.method", method, meaning);
    }

    /** "Error in its method sign()", for a class that shows the severity of a method */
    public static @NotNull @Nls String ofMethod(@NotNull String severity, @NotNull String method) {
        return MetroBundle.message("summary.group.severity.of.method", severity, method);
    }

    private static String methodCount(List<HotSpot> methods) {
        return MetroBundle.message("summary.group.methods", NumberTexts.formatCount(methods.size()));
    }

    public static @NotNull @Nls String crossing(@NotNull Crossing crossing) {
        final Metric metric = crossing.metric();
        return MetroBundle.message(crossing.severity() == Severity.ERROR
                        ? "summary.crossing.error" : "summary.crossing.warning",
                metric.getAbbreviation(), value(metric, crossing.value()), crossing.limit().side().operator(),
                ThresholdTexts.formatLimit(metric, crossing.limit().value()));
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

    // "25", "18.00%", "∞"
    static @Nls String value(Metric metric, double value) {
        if (Double.isInfinite(value)) {
            return MetroBundle.message(value > 0 ? "summary.infinity" : "summary.minus.infinity");
        }
        return MetricValueFormat.format(metric, value);
    }
}
