package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.ui.results.ChartElement;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The colours of the rectangles of the map.
final class MapFills {

    private static final MapFill[] TONES = {MapFill.Q1, MapFill.Q2, MapFill.Q3, MapFill.Q4, MapFill.Q5};

    private MapFills() {
    }

    /// @return for each value its quintile by rank, 0 to 4: min(4, 5 * (values strictly lower) / (values))
    static int @NotNull [] quintiles(double @NotNull [] values) {
        final double[] sorted = values.clone();
        Arrays.sort(sorted);
        final int[] quintiles = new int[values.length];
        for (int i = 0; i < values.length; i++) {
            final long lower = lowerCount(sorted, values[i]);
            quintiles[i] = (int) Math.min(4, 5 * lower / values.length);
        }
        return quintiles;
    }

    /// @return how many values of the sorted array are strictly lower than the value
    private static int lowerCount(double[] sorted, double value) {
        int low = 0;
        int high = sorted.length;
        while (low < high) {
            final int middle = (low + high) >>> 1;
            if (sorted[middle] < value) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    /// @param thresholds whether the metric has thresholds: the fill is then the zone of the element
    /// @return the fill of each element, by its name; NO_VALUE for an element without a current value
    static @NotNull Map<String, MapFill> of(@NotNull List<ChartElement> elements, boolean thresholds) {
        final Map<String, MapFill> fills = new HashMap<>();
        final List<ChartElement> valued = new ArrayList<>();
        for (ChartElement element : elements) {
            if (hasValue(element)) {
                valued.add(element);
            } else {
                fills.put(element.name(), MapFill.NO_VALUE);
            }
        }
        if (thresholds) {
            for (ChartElement element : valued) {
                fills.put(element.name(), switch (element.currentZone()) {
                    case WARNING -> MapFill.WARNING;
                    case ERROR -> MapFill.ERROR;
                    case OK, NONE -> MapFill.INSIDE;
                });
            }
        } else {
            final double[] values = valued.stream().mapToDouble(ChartElement::current).toArray();
            final int[] quintiles = quintiles(values);
            for (int i = 0; i < quintiles.length; i++) {
                fills.put(valued.get(i).name(), TONES[quintiles[i]]);
            }
        }
        return fills;
    }

    /// An infinite value has no colour: the dialog counts it as out of scale
    private static boolean hasValue(ChartElement element) {
        final Double value = element.current();
        return value != null && Double.isFinite(value);
    }
}
