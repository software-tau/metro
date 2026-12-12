package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsResult;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;

/**
 * The columns of a results table for the charts dialog. It keeps the rows and the results the table showed when it
 * was made, so that a table that is updated or sorted meanwhile does not mix its moments in the dialog; the data of a
 * column are collected the first time it is asked for, which the dialog does when the user switches to the metric.
 */
final class TableChartSource implements ChartSource {

    private final List<String> rows;
    private final MetricsResult results;
    private final @Nullable MetricsResult snapshotResults;
    // The elements of the rows not compared with the snapshot (MetricTableModel.Rows#notCompared)
    private final Set<String> notCompared;
    private final MetricLevel level;
    private final Map<Metric, MetricInstance> instances = new LinkedHashMap<>();
    private final Map<Metric, ChartData> collected = new HashMap<>();
    private final Metric initial;

    /**
     * @param initialColumn the column the dialog is opened from
     * @param hasCharts     whether a metric has charts, given whether the results have a snapshot of it to compare
     *                      with
     */
    TableChartSource(@NotNull MetricTableModel model, int initialColumn,
                     @NotNull BiPredicate<Metric, Boolean> hasCharts) {
        rows = model.rowsNow();
        results = model.getResults();
        snapshotResults = model.snapshotResults();
        notCompared = model.notCompared();
        level = model.level();
        initial = model.getMetricForColumn(initialColumn).getMetric();
        for (int column = 0; column < model.getColumnCount(); column++) {
            if (model.isElementColumn(column)) {
                continue;
            }
            final MetricInstance instance = model.getMetricForColumn(column);
            final Metric metric = instance.getMetric();
            if (metric.equals(initial)
                    || hasCharts.test(metric,
                    MetricTableModel.hasSnapshotFor(results, snapshotResults, notCompared, metric))) {
                instances.putIfAbsent(metric, instance);
            }
        }
    }

    @Override
    public @NotNull List<Metric> metrics() {
        return List.copyOf(instances.keySet());
    }

    @Override
    public @NotNull Metric initial() {
        return initial;
    }

    @Override
    public @NotNull ChartData data(@NotNull Metric metric) {
        final MetricInstance instance = instances.get(metric);
        if (instance == null) {
            throw new IllegalArgumentException("The table has no charts for " + metric.getId());
        }
        return collected.computeIfAbsent(metric,
                key -> ChartDataCollector.collect(rows, results, snapshotResults, notCompared, level, instance));
    }
}
