package stau.metro.ui.map;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.DoubleFunction;

/// The scale of the values that no threshold judges: up to five steps from the lowest value to the highest one, with
/// about the same number of elements each, so that one value far from the others does not leave all of them in the same
/// color. Equal values are always in the same step, and a value that most of the elements have, such as no commits,
/// leaves the other steps for the rest.
///
/// @param fills  the step of each element, and [MapFill#NO_VALUE] for one without a value
/// @param legend the steps used between the real lowest and highest values; null when no element has a value
public record MapScale(@NotNull Map<MapElement, MapFill> fills, @Nullable MapLegend.Scale legend) {

    private static final MapFill[] STEPS = {MapFill.STEP_1, MapFill.STEP_2, MapFill.STEP_3, MapFill.STEP_4,
            MapFill.STEP_5};

    /// @param values the value of each element, which may be infinite; null for none
    /// @param format the text of a value in the legend
    public static @NotNull MapScale of(@NotNull Map<MapElement, Double> values,
                                       @NotNull DoubleFunction<String> format) {
        final double[] sorted = values.values().stream().filter(MapScale::isValue)
                .mapToDouble(Double::doubleValue).sorted().toArray();
        final Map<Double, Integer> stepOf = steps(sorted);
        final Map<MapElement, MapFill> fills = new HashMap<>();
        final double[] lowest = new double[STEPS.length];
        final double[] highest = new double[STEPS.length];
        Arrays.fill(lowest, Double.POSITIVE_INFINITY);
        Arrays.fill(highest, Double.NEGATIVE_INFINITY);
        for (Map.Entry<MapElement, Double> entry : values.entrySet()) {
            if (!isValue(entry.getValue())) {
                fills.put(entry.getKey(), MapFill.NO_VALUE);
                continue;
            }
            final double value = entry.getValue();
            final int step = stepOf.get(key(value));
            fills.put(entry.getKey(), STEPS[step]);
            lowest[step] = Math.min(lowest[step], value);
            highest[step] = Math.max(highest[step], value);
        }
        return new MapScale(Map.copyOf(fills), sorted.length == 0 ? null : legend(sorted, lowest, highest, format));
    }

    private static boolean isValue(@Nullable Double value) {
        return value != null && !Double.isNaN(value);
    }

    /// @param sorted the values, from the lowest one
    /// @return the step of each value, 0 to 4: the lowest is in the first step and, when there is another one, the
    ///         highest in the last, so that the ends of the legend are those of the colors
    static @NotNull Map<Double, Integer> steps(double @NotNull [] sorted) {
        final SortedMap<Double, Integer> counts = new TreeMap<>();
        for (double value : sorted) {
            counts.merge(key(value), 1, Integer::sum);
        }
        final Map<Double, Integer> steps = new HashMap<>();
        int step = 0;
        int inStep = 0;                      // elements in the step so far
        int elements = sorted.length;        // from the step on
        int different = counts.size();       // values from this one on
        for (Map.Entry<Double, Integer> value : counts.entrySet()) {
            final int count = value.getValue();
            if (inStep > 0 && step < STEPS.length - 1
                    && (different < STEPS.length - step || isFull(inStep, count, elements, STEPS.length - step))) {
                elements -= inStep;
                inStep = 0;
                step++;
            }
            steps.put(value.getKey(), step);
            inStep += count;
            different--;
        }
        final int last = step;
        if (last > 0 && last < STEPS.length - 1) {
            steps.replaceAll((value, used) -> Math.round((float) used * (STEPS.length - 1) / last));
        }
        return steps;
    }

    /// @return whether the elements of the next value would take the step further from its part than it is now
    private static boolean isFull(int inStep, int next, int elements, int steps) {
        final double part = (double) elements / steps;
        return inStep + next - part > part - inStep;
    }

    // 0 and -0 are the same value
    private static @NotNull Double key(double value) {
        return value + 0.0;
    }

    private static MapLegend.Scale legend(double[] sorted, double[] lowest, double[] highest,
                                          DoubleFunction<String> format) {
        final List<MapLegend.Entry> steps = new ArrayList<>(STEPS.length);
        for (int step = 0; step < STEPS.length; step++) {
            if (lowest[step] <= highest[step]) {
                final String from = format.apply(lowest[step]);
                final String to = format.apply(highest[step]);
                steps.add(new MapLegend.Entry(STEPS[step], "",
                        from.equals(to) ? from : MetroBundle.message("map.legend.range", from, to)));
            }
        }
        return new MapLegend.Scale(format.apply(sorted[0]), steps,
                steps.size() == 1 ? "" : format.apply(sorted[sorted.length - 1]));
    }
}
