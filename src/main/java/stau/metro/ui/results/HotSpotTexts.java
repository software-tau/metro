package stau.metro.ui.results;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.help.ThresholdTexts;
import stau.metro.hotspots.Change;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotGroup;
import stau.metro.hotspots.HotSpotReport;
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
final class HotSpotTexts {

    private HotSpotTexts() {
    }

    static @NotNull @Nls String explanation(@NotNull HotSpot hotSpot) {
        return hotSpot.crossings().stream().map(HotSpotTexts::crossing)
                .reduce((first, second) -> MetroBundle.message("summary.joined", first, second))
                .orElse("");
    }

    /** "methods beyond thresholds: 2 · in error: 1"; without the errors when there are none */
    static @NotNull @Nls String methods(@NotNull List<HotSpot> methods) {
        final String count = methodCount(methods);
        final long errors = methods.stream().filter(method -> method.severity() == Severity.ERROR).count();
        return errors == 0 ? count : MetroBundle.message("summary.joined", count,
                MetroBundle.message("summary.group.errors", NumberTexts.formatCount(errors)));
    }

    /** The crossings of the element and, with methods, their count; for a context row, methods(…) alone */
    static @NotNull @Nls String explanation(@NotNull HotSpotGroup group) {
        final HotSpot hotSpot = group.hotSpot();
        if (hotSpot == null) {
            return methods(group.methods());
        }
        final String crossings = explanation(hotSpot);
        return group.methods().isEmpty()
                ? crossings : MetroBundle.message("summary.joined", crossings, methodCount(group.methods()));
    }

    /** "p.Util, collapsed, methods beyond thresholds: 2" */
    static @NotNull @Nls String groupName(@NotNull String name, boolean expanded, int methods) {
        return MetroBundle.message(expanded ? "summary.group.expanded" : "summary.group.collapsed", name,
                MetroBundle.message("summary.group.methods", NumberTexts.formatCount(methods)));
    }

    private static String methodCount(List<HotSpot> methods) {
        return MetroBundle.message("summary.group.methods", NumberTexts.formatCount(methods.size()));
    }

    static @NotNull @Nls String crossing(@NotNull Crossing crossing) {
        final Metric metric = crossing.metric();
        return MetroBundle.message(crossing.severity() == Severity.ERROR
                        ? "summary.crossing.error" : "summary.crossing.warning",
                metric.getAbbreviation(), value(metric, crossing.value()), crossing.limit().side().operator(),
                ThresholdTexts.formatLimit(metric, crossing.limit().value()));
    }

    /** "+50%" above a limit, "-75%" below one; the plain distance for a limit of 0 ("+3"); "∞" for an infinite value */
    static @NotNull @Nls String excess(@NotNull Crossing crossing) {
        final double excess = crossing.excess();
        if (Double.isInfinite(excess)) {
            return MetroBundle.message("summary.infinity");
        }
        final String sign = crossing.limit().side() == Side.ABOVE ? "+" : "-";
        return sign + NumberTexts.format(Math.abs(excess), crossing.limit().value() != 0);
    }

    static @NotNull @Nls String globalLine(@NotNull HotSpotReport report) {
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
    static @NotNull @Nls String emptySummary(@NotNull HotSpotReport report) {
        if (report.hasThresholds()) {
            return noHotSpots(report);
        }
        if (!report.profileHasThresholds()) {
            return noThresholds(report);
        }
        return report.needsRecalculation() ? notCalculated(report) : notMeasured(report);
    }

    static @NotNull @Nls String noHotSpots(@NotNull HotSpotReport report) {
        final String elements = NumberTexts.formatCount(report.elementCount());
        final String line = MetroBundle.message("summary.no.hot.spots", elements);
        return withResolved(line, report, report.hasSnapshot() && report.resolvedCount() > 0);
    }

    static @NotNull @Nls String noThresholds(@NotNull HotSpotReport report) {
        return MetroBundle.message("summary.no.thresholds");
    }

    static @NotNull @Nls String notMeasured(@NotNull HotSpotReport report) {
        final String elements = NumberTexts.formatCount(report.elementCount());
        return MetroBundle.message("summary.not.measured", elements);
    }

    static @NotNull @Nls String notCalculated(@NotNull HotSpotReport report) {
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
    static @NotNull List<String> incompleteMetrics(@NotNull MetricsRun run, @Nullable MetricsRun snapshot) {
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

    static @NotNull @Nls String change(@NotNull Change change) {
        return switch (change) {
            case NONE -> "";
            case NEW -> MetroBundle.message("summary.change.new");
            case WORSE -> MetroBundle.message("summary.change.worse");
        };
    }

    static @NotNull @Nls String level(@NotNull MetricLevel level) {
        return LevelNames.shortName(level);
    }

    private static String value(Metric metric, double value) {
        if (Double.isInfinite(value)) {
            return MetroBundle.message(value > 0 ? "summary.infinity" : "summary.minus.infinity");
        }
        return MetricValueFormat.format(metric, value);
    }
}
