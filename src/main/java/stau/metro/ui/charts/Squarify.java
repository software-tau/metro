package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/// Squarified treemap (Bruls, Huizing, van Wijk, 2000): areas proportional to the weights, as square as it can.
final class Squarify {

    private Squarify() {
    }

    /// @param weights of the items, in any order; an item whose weight is not a positive number gets no rectangle
    /// @return four numbers per item, in the order of the weights: x, y, width and height (0, 0, 0, 0 for an item
    ///         without a rectangle, and for every item when the bounds have no area)
    static double @NotNull [] layout(double @NotNull [] weights, double x, double y, double width, double height) {
        final double[] rects = new double[4 * weights.length];
        if (!(width > 0) || !(height > 0)) {
            return rects;
        }
        final List<Integer> order = new ArrayList<>(weights.length);
        double total = 0;
        for (int i = 0; i < weights.length; i++) {
            if (isWeight(weights[i])) {
                order.add(i);
                total += weights[i];
            }
        }
        if (order.isEmpty()) {
            return rects;
        }
        order.sort(Comparator.<Integer>comparingDouble(i -> weights[i]).reversed()
                .thenComparingInt(Integer::intValue));
        final double scale = width * height / total;
        final double[] areas = new double[order.size()];
        for (int k = 0; k < areas.length; k++) {
            areas[k] = weights[order.get(k)] * scale;
        }

        int next = 0;
        while (next < areas.length) {
            final double side = Math.min(width, height);
            int end = next + 1;
            double sum = areas[next];
            while (end < areas.length
                    && worst(areas, next, end + 1, sum + areas[end], side) <= worst(areas, next, end, sum, side)) {
                sum += areas[end];
                end++;
            }
            final double thickness = sum / side;
            double offset = 0;
            for (int k = next; k < end; k++) {
                final int item = order.get(k);
                final double length = areas[k] / thickness;
                if (width >= height) {
                    set(rects, item, x, y + offset, thickness, length);
                } else {
                    set(rects, item, x + offset, y, length, thickness);
                }
                offset += length;
            }
            if (width >= height) {
                x += thickness;
                width -= thickness;
            } else {
                y += thickness;
                height -= thickness;
            }
            next = end;
        }
        return rects;
    }

    private static boolean isWeight(double weight) {
        return weight > 0 && Double.isFinite(weight);
    }

    /// @return the worst aspect ratio of the row areas[from, to), whose sum is `sum`, laid along `side`; the areas
    ///         go from the largest to the smallest
    private static double worst(double[] areas, int from, int to, double sum, double side) {
        final double max = areas[from];
        final double min = areas[to - 1];
        final double side2 = side * side;
        final double sum2 = sum * sum;
        return Math.max(side2 * max / sum2, sum2 / (side2 * min));
    }

    private static void set(double[] rects, int item, double x, double y, double width, double height) {
        rects[4 * item] = x;
        rects[4 * item + 1] = y;
        rects[4 * item + 2] = width;
        rects[4 * item + 3] = height;
    }
}
