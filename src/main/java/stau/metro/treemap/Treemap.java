package stau.metro.treemap;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/// The rectangles of a map, the one of the results window and the one of the HTML report: areas proportional to the
/// weights, as square as they can be (the squarified treemap of Bruls, Huizing and van Wijk, 2000).
public final class Treemap {

    private static final Rect NONE = new Rect(0, 0, 0, 0);

    public record Rect(double x, double y, double width, double height) {

        public boolean hasArea() {
            return width > 0 && height > 0;
        }
    }

    private final double[] weights;
    // The items with a weight, from the largest to the smallest
    private final int[] order;
    private final Rect[] rects;

    private Treemap(double[] weights) {
        this.weights = weights;
        order = IntStream.range(0, weights.length).filter(i -> weights[i] > 0 && Double.isFinite(weights[i])).boxed()
                .sorted(Comparator.<Integer>comparingDouble(i -> weights[i]).reversed())
                .mapToInt(Integer::intValue).toArray();
        rects = new Rect[weights.length];
        Arrays.fill(rects, NONE);
    }

    /// @param weights of the items, in any order: the larger ones are first in the map, and of the same weight, the one
    ///                that comes first here
    /// @return a rectangle inside the bounds for each item, in the order of the weights; without area for one whose
    ///         weight is not a positive number, and for all of them when the bounds have none
    public static @NotNull List<Rect> layout(double @NotNull [] weights, @NotNull Rect bounds) {
        final Treemap map = new Treemap(weights);
        if (bounds.hasArea()) {
            map.fill(bounds);
        }
        return Collections.unmodifiableList(new ArrayList<>(Arrays.asList(map.rects)));
    }

    private double weight(int place) {
        return weights[order[place]];
    }

    private void fill(Rect bounds) {
        double left = 0;
        for (int place = 0; place < order.length; place++) {
            left += weight(place);
        }
        Rect free = bounds;
        int next = 0;
        while (next < order.length) {
            // the scale is taken from what is left, so that rounding errors do not add up to a rectangle out of bounds
            final double scale = free.width() * free.height() / left;
            final double side = Math.min(free.width(), free.height());
            int end = next + 1;
            double sum = weight(next);
            while (end < order.length && worstRatio(next, end + 1, sum + weight(end), scale, side)
                    <= worstRatio(next, end, sum, scale, side)) {
                sum += weight(end);
                end++;
            }
            free = row(next, end, sum, sum * scale / side, free);
            left -= sum;
            next = end;
        }
    }

    // Lays the items from `next` to `end` along the short side of the free space, and returns the space left
    private Rect row(int next, int end, double sum, double thickness, Rect free) {
        final boolean column = free.width() >= free.height();
        final double side = column ? free.height() : free.width();
        double offset = 0;
        for (int place = next; place < end; place++) {
            final double length = side * weight(place) / sum;
            rects[order[place]] = column ? new Rect(free.x(), free.y() + offset, thickness, length)
                    : new Rect(free.x() + offset, free.y(), length, thickness);
            offset += length;
        }
        return column
                ? new Rect(free.x() + thickness, free.y(), Math.max(0, free.width() - thickness), free.height())
                : new Rect(free.x(), free.y() + thickness, free.width(), Math.max(0, free.height() - thickness));
    }

    // The worst aspect ratio of the row of the items from `next` to `end`
    private double worstRatio(int next, int end, double sum, double scale, double side) {
        final double area = sum * scale;
        final double side2 = side * side;
        return Math.max(side2 * weight(next) * scale / (area * area),
                area * area / (side2 * weight(end - 1) * scale));
    }
}
