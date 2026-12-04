package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.profile.Side;
import stau.metro.thresholds.Limit;
import stau.metro.ui.results.ChartElement;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Cumulative distribution of the current values.
 */
public final class Ecdf {

    static final int MAX_POINTS = 2000;

    /**
     * @param percent percentage (0–100) of the values that are ≤ {@code value}
     */
    public record Point(double value, double percent) {
    }

    private final double[] sorted;

    private Ecdf(double[] sorted) {
        this.sorted = sorted;
    }

    /**
     * @return the distribution of the current values, or null if there are none
     */
    public static @Nullable Ecdf of(@NotNull List<ChartElement> elements) {
        final double[] values = elements.stream()
                .map(ChartElement::current)
                .filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue)
                .sorted()
                .toArray();
        return values.length == 0 ? null : new Ecdf(values);
    }

    public int count() {
        return sorted.length;
    }

    public double max() {
        return sorted[sorted.length - 1];
    }

    /**
     * @return the nearest-rank quantile: the smallest value with at least {@code fraction} of the values ≤ it
     */
    public double quantile(double fraction) {
        final int rank = (int) Math.ceil(fraction * sorted.length);
        return sorted[Math.max(0, Math.min(sorted.length, rank) - 1)];
    }

    /**
     * @return the percentage (0–100) of the values ≤ {@code x}
     */
    public double percentAtMost(double x) {
        return 100.0 * countBefore(x, true) / sorted.length;
    }

    /**
     * @return the percentage (0–100) of the values < {@code x}
     */
    public double percentBelow(double x) {
        return 100.0 * countBefore(x, false) / sorted.length;
    }

    private int countBefore(double x, boolean inclusive) {
        int low = 0;
        int high = sorted.length;
        while (low < high) {
            final int middle = (low + high) >>> 1;
            if (inclusive ? sorted[middle] <= x : sorted[middle] < x) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    /**
     * @return the percentage on the left of the line of a limit: values ≤ it for "above" limits, < it for "below"
     */
    public double percentLeftOf(@NotNull Limit limit) {
        return limit.side() == Side.ABOVE ? percentAtMost(limit.value()) : percentBelow(limit.value());
    }

    /**
     * @return one step per distinct value, reduced to at most {@link #MAX_POINTS} points taken at evenly spaced
     * quantiles (the minimum and the maximum are always kept)
     */
    public @NotNull List<Point> points() {
        final List<Point> points = new ArrayList<>();
        for (int i = 0; i < sorted.length; i++) {
            if (i == sorted.length - 1 || sorted[i] != sorted[i + 1]) {
                points.add(new Point(sorted[i], 100.0 * (i + 1) / sorted.length));
            }
        }
        if (points.size() <= MAX_POINTS) {
            return points;
        }
        final List<Point> reduced = new ArrayList<>(MAX_POINTS);
        for (int k = 0; k < MAX_POINTS; k++) {
            final double value = quantile((double) k / (MAX_POINTS - 1));
            if (reduced.isEmpty() || reduced.get(reduced.size() - 1).value() != value) {
                reduced.add(new Point(value, percentAtMost(value)));
            }
        }
        return reduced;
    }
}
