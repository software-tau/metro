package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;
import stau.metro.catalog.Direction;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.ThresholdResolver;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Snapshot of one column of the results table, taken when the charts dialog opens: what the results give to the
 * charts ({@link ChartsProvider}).
 *
 * @param direction  {@link Direction#NEUTRAL} for metrics without a concept in the catalog
 * @param limits     effective thresholds of the metric in the selected profile; empty when it has none
 * @param outOfScale elements whose current value is infinite: they have no value in the charts but are not missing
 */
public record ChartData(@NotNull Metric metric, @NotNull Direction direction, @NotNull List<Limit> limits,
                        boolean hasSnapshot, @NotNull List<ChartElement> elements, int outOfScale) {

    public ChartData(@NotNull Metric metric, @NotNull Direction direction, @NotNull List<Limit> limits,
                     boolean hasSnapshot, @NotNull List<ChartElement> elements) {
        this(metric, direction, limits, hasSnapshot, elements, 0);
    }

    /**
     * The data of a metric taken from the values of a whole run rather than from a table: the zone of each value
     * is the one the limits give it, and there is no snapshot.
     *
     * @param values the value of each element, by the key of the element
     */
    public static @NotNull ChartData ofValues(@NotNull Metric metric, @NotNull List<Limit> limits,
                                              @NotNull Map<String, Double> values) {
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric);
        final List<ChartElement> elements = new ArrayList<>(values.size());
        int outOfScale = 0;
        for (Map.Entry<String, Double> entry : values.entrySet()) {
            final double value = entry.getValue();
            final boolean finite = Double.isFinite(value);
            if (Double.isInfinite(value)) {
                outOfScale++;
            }
            final Double current = finite ? value : null;
            elements.add(new ChartElement(entry.getKey(), current,
                    null, ThresholdResolver.assess(limits, current).severity(), Severity.NONE));
        }
        return new ChartData(metric, concept == null ? Direction.NEUTRAL : concept.direction(), limits, false,
                List.copyOf(elements), outOfScale);
    }

    public boolean isRatio() {
        return metric.getAggregation() == Aggregation.RATIO;
    }

    /**
     * @return the text to show for each element name
     */
    public @NotNull Map<String, String> shownNames() {
        final Map<String, String> names = new HashMap<>();
        for (ChartElement element : elements) {
            names.putIfAbsent(element.name(), element.shownName());
        }
        return names;
    }

    public boolean hasThresholds() {
        return !limits.isEmpty();
    }

    /**
     * @return the elements with a current value
     */
    public @NotNull List<ChartElement> valued() {
        return elements.stream().filter(element -> element.current() != null).toList();
    }

    public int missingCount() {
        return elements.size() - valued().size() - outOfScale;
    }
}
