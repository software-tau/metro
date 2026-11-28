package stau.metro.ui.results;

import com.intellij.openapi.util.Pair;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.catalog.Direction;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.core.Metric;
import stau.metro.profile.MetricInstance;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.ThresholdResolver;
import stau.metro.ui.charts.ChartData;
import stau.metro.ui.charts.ChartElement;

import java.util.ArrayList;
import java.util.List;

/**
 * Takes the snapshot of one column of the results table that the charts dialog shows.
 */
final class ChartDataCollector {

    private ChartDataCollector() {
    }

    static @NotNull ChartData collect(@NotNull MetricTableModel model, int modelColumn) {
        final MetricInstance instance = model.getMetricForColumn(modelColumn);
        final Metric metric = instance.getMetric();
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric);
        final Direction direction = concept == null ? Direction.NEUTRAL : concept.direction();
        final List<Limit> limits = ThresholdResolver.effectiveLimits(instance);
        final int rows = model.getElementRowCount();
        final int elementColumn = model.getElementColumn();
        final List<ChartElement> elements = new ArrayList<>(rows);
        int outOfScale = 0;
        for (int row = 0; row < rows; row++) {
            final String name = (String) model.getValueAt(row, elementColumn);
            final Object value = model.getValueAt(row, modelColumn);
            final Double current;
            final Double previous;
            final Object currentValue;
            if (value instanceof Pair<?, ?> pair) {
                currentValue = pair.getFirst();
                current = finite(currentValue);
                previous = finite(pair.getSecond());
            } else {
                currentValue = value;
                current = finite(value);
                previous = null;
            }
            if (currentValue instanceof Double number && Double.isInfinite(number)) {
                outOfScale++;
            }
            // The text the table shows: the description of a file type, whose name only finds its row
            final String shown = model.getElementText(row, name);
            elements.add(new ChartElement(name, current, previous, zone(limits, current), zone(limits, previous),
                    shown.equals(name) ? null : shown));
        }
        return new ChartData(metric, direction, limits,
                model.hasSnapshotFor(metric), List.copyOf(elements), outOfScale);
    }

    private static @Nullable Double finite(@Nullable Object value) {
        return value instanceof Double number && Double.isFinite(number) ? number : null;
    }

    private static @NotNull Severity zone(@NotNull List<Limit> limits, @Nullable Double value) {
        return ThresholdResolver.assess(limits, value).severity();
    }
}
