package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartElement;

import java.util.ArrayList;
import java.util.List;

/**
 * Bars of the distribution histogram, each split by zone.
 */
public final class Binning {

    static final int TARGET_BINS = 20;
    static final int MAX_UNIT_RANGE = 40;
    private static final double INTEGRAL_TOLERANCE = 1e-7;
    private static final double INDEX_TOLERANCE = 1e-9;
    private static final double EDGE_SCALE = 1e9;

    /**
     * One bar: the values in (lower, upper] (or [lower, upper) when every limit is "below"), counted by zone.
     */
    public record Bin(double lower, double upper, int ok, int warning, int error, int none) {

        public int total() {
            return ok + warning + error + none;
        }

        private Bin between(double from, double to) {
            return new Bin(from, to, ok, warning, error, none);
        }

        public int count(@NotNull Severity zone) {
            return switch (zone) {
                case OK -> ok;
                case WARNING -> warning;
                case ERROR -> error;
                case NONE -> none;
            };
        }
    }

    /**
     * @param unitBins one bar per integer value, from value − 0.5 to value + 0.5
     * @param integral every value is an integer and the metric is not a ratio
     */
    public record Result(@NotNull List<Bin> bins, boolean unitBins, boolean integral) {

        public double min() {
            return bins.isEmpty() ? 0 : bins.get(0).lower();
        }

        public double max() {
            return bins.isEmpty() ? 0 : bins.get(bins.size() - 1).upper();
        }
    }

    private Binning() {
    }

    /**
     * @param ratio the values are fractions shown as percentages: no bar per integer value nor integer widths, which
     *              would turn 0 % and 100 % into bars from -50 % to 150 %
     */
    public static @NotNull Result of(@NotNull List<ChartElement> elements, @NotNull List<Limit> limits,
                                    boolean ratio) {
        return of(elements, limits, ratio, false);
    }

    /**
     * @param continuous the values are positions on a scale, not counts: they are never integral, even if a few are
     *                   whole numbers, so the bars never are one per value nor of integer widths
     */
    static @NotNull Result of(@NotNull List<ChartElement> elements, @NotNull List<Limit> limits, boolean ratio,
                              boolean continuous) {
        final List<ChartElement> valued = elements.stream().filter(element -> element.current() != null).toList();
        if (valued.isEmpty()) {
            return new Result(List.of(), false, false);
        }
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        boolean integral = !ratio && !continuous;
        for (ChartElement element : valued) {
            final double value = element.current();
            min = Math.min(min, value);
            max = Math.max(max, value);
            integral &= isWhole(value);
        }
        if (integral && max - min <= MAX_UNIT_RANGE) {
            return unitBins(valued, (long) Math.rint(min), (long) Math.rint(max));
        }
        double raw = max > min ? (max - min) / TARGET_BINS : Math.abs(max) / TARGET_BINS;
        if ((ratio || continuous) && raw == 0) {
            raw = 1.0 / TARGET_BINS; // every value is 0 % (or at 0): bars of 5 points, not of 100
        }
        final double width = AxisTicks.niceStep(raw, integral);
        final double anchor = anchor(limits, min, width);
        final boolean closedAbove = closedAbove(limits);
        final long first = index(min, anchor, width, closedAbove);
        final long last = index(max, anchor, width, closedAbove);
        final int[][] counts = new int[(int) (last - first + 1)][Severity.values().length];
        for (ChartElement element : valued) {
            final int bin = (int) (index(element.current(), anchor, width, closedAbove) - first);
            counts[bin][element.currentZone().ordinal()]++;
        }
        final List<Bin> bins = new ArrayList<>(counts.length);
        for (int i = 0; i < counts.length; i++) {
            final double lower = anchor + (first + i) * width;
            bins.add(bin(clean(lower), clean(lower + width), counts[i]));
        }
        return new Result(min >= 0 ? notBelowZero(bins, width) : List.copyOf(bins), false, integral);
    }

    // The bars follow the thresholds, so the first one may start below 0 with no value there, as if a count could be
    // negative. It starts at 0 then, or the second one does, with the values of both, when less than half of it is left
    private static List<Bin> notBelowZero(List<Bin> bins, double width) {
        final Bin first = bins.get(0);
        if (first.lower() >= 0) {
            return List.copyOf(bins);
        }
        final List<Bin> result = new ArrayList<>(bins);
        if (first.upper() >= width / 2) {
            result.set(0, first.between(0, first.upper()));
        } else if (bins.size() == 1) {
            result.set(0, first.between(0, clean(first.upper() + width)));
        } else {
            final Bin second = result.remove(1);
            result.set(0, new Bin(0, second.upper(), first.ok() + second.ok(), first.warning() + second.warning(),
                    first.error() + second.error(), first.none() + second.none()));
        }
        return List.copyOf(result);
    }

    /**
     * @return where to draw the line of a limit: on the limit, or between the last bar inside and the first outside
     * when there is one bar per integer value
     */
    public static double linePosition(@NotNull Limit limit, @NotNull Result result) {
        if (!result.unitBins()) {
            return limit.value();
        }
        return limit.side() == Side.ABOVE
                ? Math.floor(limit.value() + INTEGRAL_TOLERANCE) + 0.5
                : Math.ceil(limit.value() - INTEGRAL_TOLERANCE) - 0.5;
    }

    /** @return whether a value is a whole number up to floating point noise: the one test the charts share */
    static boolean isWhole(double value) {
        return Math.abs(value - Math.rint(value)) < INTEGRAL_TOLERANCE;
    }

    /**
     * @return whether the ticks of an axis of the data are whole numbers: every value is, and the metric is not a
     * ratio. Asked of the data as they are, not of their positions on a logarithmic scale
     */
    static boolean isIntegral(@NotNull ChartData data) {
        return !data.isRatio() && data.valued().stream().allMatch(element -> isWhole(element.current()));
    }

    private static Result unitBins(List<ChartElement> valued, long min, long max) {
        final int[][] counts = new int[(int) (max - min + 1)][Severity.values().length];
        for (ChartElement element : valued) {
            counts[(int) (Math.rint(element.current()) - min)][element.currentZone().ordinal()]++;
        }
        final List<Bin> bins = new ArrayList<>(counts.length);
        for (int i = 0; i < counts.length; i++) {
            bins.add(bin(min + i - 0.5, min + i + 0.5, counts[i]));
        }
        return new Result(List.copyOf(bins), true, true);
    }

    // Without the floating point noise of anchor + k * width (0.15000000000000002) and without a negative zero
    private static double clean(double edge) {
        return Math.rint(edge * EDGE_SCALE) / EDGE_SCALE + 0.0;
    }

    /**
     * @return whether the bars include their upper edge, as they do unless every limit is "below"
     */
    static boolean closedAbove(@NotNull List<Limit> limits) {
        return !allBelow(limits);
    }

    private static Bin bin(double lower, double upper, int[] counts) {
        return new Bin(lower, upper, counts[Severity.OK.ordinal()], counts[Severity.WARNING.ordinal()],
                counts[Severity.ERROR.ordinal()], counts[Severity.NONE.ordinal()]);
    }

    private static double anchor(List<Limit> limits, double min, double width) {
        for (ThresholdLevel level : ThresholdLevel.values()) {
            for (Limit limit : limits) {
                if (limit.level() == level) {
                    return limit.value();
                }
            }
        }
        return Math.floor(min / width) * width;
    }

    private static boolean allBelow(List<Limit> limits) {
        return !limits.isEmpty() && limits.stream().allMatch(limit -> limit.side() == Side.BELOW);
    }

    private static long index(double value, double anchor, double width, boolean closedAbove) {
        final double position = (value - anchor) / width;
        final double nearest = Math.rint(position);
        final double snapped = Math.abs(position - nearest) < INDEX_TOLERANCE ? nearest : position;
        return closedAbove ? (long) Math.ceil(snapped) - 1 : (long) Math.floor(snapped);
    }
}
