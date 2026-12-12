package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.catalog.Direction;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.profile.MetricInstance;
import stau.metro.run.ElementNames;
import stau.metro.run.MetricsResult;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.ThresholdResolver;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Takes the snapshot of one column of the results table that the charts dialog shows.
 */
final class ChartDataCollector {

    private ChartDataCollector() {
    }

    static @NotNull ChartData collect(@NotNull MetricTableModel model, int modelColumn) {
        return collect(model.rowsNow(), model.getResults(), model.snapshotResults(), model.notCompared(),
                model.level(), model.getMetricForColumn(modelColumn));
    }

    /**
     * @param rows            the elements of the table, in its order
     * @param snapshotResults the results the values are compared with, or null
     * @param instance        the metric of the column, with the thresholds of the profile
     */
    static @NotNull ChartData collect(@NotNull List<String> rows, @NotNull MetricsResult results,
                                      @Nullable MetricsResult snapshotResults, @NotNull MetricLevel level,
                                      @NotNull MetricInstance instance) {
        return collect(rows, results, snapshotResults, Set.of(), level, instance);
    }

    /**
     * The same, with a snapshot of the files changed since a reference.
     *
     * @param notCompared the elements of the rows not compared with the snapshot
     *                    ({@link MetricTableModel.Rows#notCompared}): they have no value in it, and are not added
     */
    static @NotNull ChartData collect(@NotNull List<String> rows, @NotNull MetricsResult results,
                                      @Nullable MetricsResult snapshotResults, @NotNull Set<String> notCompared,
                                      @NotNull MetricLevel level, @NotNull MetricInstance instance) {
        final Metric metric = instance.getMetric();
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric);
        final Direction direction = concept == null ? Direction.NEUTRAL : concept.direction();
        final List<Limit> limits = ThresholdResolver.effectiveLimits(instance);
        final List<ChartElement> elements = new ArrayList<>(rows.size());
        int outOfScale = 0;
        for (String name : rows) {
            final Double currentValue = results.getValueForMetric(metric, name);
            final Double current = finite(currentValue);
            final boolean uncompared = snapshotResults != null && notCompared.contains(name);
            final Double previous = snapshotResults == null || uncompared ? null
                    : finite(snapshotResults.getValueForMetric(metric, name));
            if (currentValue != null && Double.isInfinite(currentValue)) {
                outOfScale++;
            }
            // The text the table shows: the description of a file type, whose name only finds its row
            final String shown = ElementNames.of(level, results, snapshotResults, name);
            elements.add(new ChartElement(name, current, previous, zone(limits, current), zone(limits, previous),
                    shown.equals(name) ? null : shown, uncompared));
        }
        return new ChartData(metric, direction, limits,
                MetricTableModel.hasSnapshotFor(results, snapshotResults, metric), List.copyOf(elements), outOfScale);
    }

    private static @Nullable Double finite(@Nullable Double value) {
        return value != null && Double.isFinite(value) ? value : null;
    }

    private static @NotNull Severity zone(@NotNull List<Limit> limits, @Nullable Double value) {
        return ThresholdResolver.assess(limits, value).severity();
    }
}
