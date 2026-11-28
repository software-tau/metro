package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.catalog.Direction;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.thresholds.Limit;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Snapshot of one column of the results table, taken when the charts dialog opens.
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

    public @NotNull ZoneCounts currentZones() {
        return ZoneCounts.of(valued().stream().map(ChartElement::currentZone).toList());
    }
}
