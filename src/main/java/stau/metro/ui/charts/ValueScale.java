package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.thresholds.Limit;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartElement;

import java.util.ArrayList;
import java.util.List;

/**
 * The scale of the value axis of the distribution and the cumulative distribution: the values as they are, or on a
 * logarithmic scale for the metrics whose few large values hide the rest (lines, complexity).
 * <p>
 * The logarithmic scale is that of log₁₀(1 + x), not of log₁₀(x): zero, which is a common value, has a place (0) and
 * the scale never fails. The axis says so in its title, and its ticks are labelled with the values, not with their
 * logarithms. The charts are built on the <em>positions</em> of the values, {@link #position}, and show the values
 * back with {@link #value}: {@link #apply(ChartData)} gives the data on the scale.
 */
final class ValueScale {

    static final ValueScale LINEAR = new ValueScale(false);
    static final ValueScale LOG = new ValueScale(true);

    private static final double[] MULTIPLIERS = {1, 2, 5};
    private static final int MIN_EXPONENT = -3;
    private static final int MAX_EXPONENT = 15;
    private static final double TOLERANCE = 1e-9;

    private final boolean log;

    private ValueScale(boolean log) {
        this.log = log;
    }

    boolean isLog() {
        return log;
    }

    /**
     * @return the scale the user asked for, when the data allow it: the logarithmic one needs values that are not
     * negative, and does not apply to ratios, which are fractions of a whole
     */
    static @NotNull ValueScale of(boolean logarithmic, @NotNull ChartData data) {
        return logarithmic && applicable(data) ? LOG : LINEAR;
    }

    /**
     * @return whether the data can be on a logarithmic scale: there are values, none is negative, and the metric is
     * not a ratio
     */
    static boolean applicable(@NotNull ChartData data) {
        if (data.isRatio()) {
            return false;
        }
        boolean any = false;
        for (ChartElement element : data.elements()) {
            final Double value = element.current();
            if (value != null) {
                if (value < 0) {
                    return false;
                }
                any = true;
            }
        }
        return any;
    }

    /**
     * @return where a value goes on the axis
     */
    double position(double value) {
        return log ? Math.log10(1 + Math.max(value, 0)) : value;
    }

    /**
     * @return the value at a position of the axis
     */
    double value(double position) {
        return log ? Math.pow(10, position) - 1 : position;
    }

    /**
     * @return the data with the values and the limits at their positions on the axis; the same data if it is linear.
     * The zones stay those of the values.
     */
    @NotNull ChartData apply(@NotNull ChartData data) {
        if (!log) {
            return data;
        }
        final List<ChartElement> elements = new ArrayList<>(data.elements().size());
        for (ChartElement element : data.elements()) {
            elements.add(new ChartElement(element.name(), positionOrNull(element.current()), positionOrNull(element.previous()),
                    element.currentZone(), element.previousZone(), element.display(), element.notCompared()));
        }
        final List<Limit> limits = new ArrayList<>(data.limits().size());
        for (Limit limit : data.limits()) {
            limits.add(apply(limit));
        }
        return new ChartData(data.metric(), data.direction(), List.copyOf(limits), data.hasSnapshot(),
                List.copyOf(elements), data.outOfScale());
    }

    private Double positionOrNull(Double value) {
        return value == null ? null : position(value.doubleValue());
    }

    /**
     * @return the limit at its position on the axis
     */
    @NotNull Limit apply(@NotNull Limit limit) {
        return log ? new Limit(limit.side(), limit.level(), position(limit.value()), limit.source()) : limit;
    }

    /**
     * @return the axis title: the metric, and on a logarithmic scale what the axis is
     */
    @NotNull String axisTitle(@NotNull Metric metric) {
        return log ? MetroBundle.message("charts.axis.metric.log", metric.getDisplayName(), metric.getAbbreviation())
                : ChartTexts.axisTitle(metric);
    }

    /**
     * @param min the first position of the axis
     * @param max the last
     * @return about {@code target} ticks between them. Linear ticks are those of {@link AxisTicks}; the logarithmic
     * ones are at 0 and at 1, 2 and 5 × 10ⁿ, or only at 0 and the powers of 10 when those are too many, and are
     * labelled with their values.
     */
    @NotNull AxisTicks.Ticks ticks(double min, double max, int target, boolean integral, boolean percent) {
        return log ? logTicks(min, max, target, integral) : AxisTicks.of(min, max, target, integral, percent);
    }

    private AxisTicks.Ticks logTicks(double min, double max, int target, boolean integral) {
        final double gap = (max - min) / (2.0 * target);
        List<Double> values = spaced(candidates(min, max, MULTIPLIERS, integral), gap);
        if (values.size() > target) {
            values = spaced(candidates(min, max, new double[]{1}, integral), gap);
        }
        while (values.size() > target) {
            // every other one, keeping the first
            final List<Double> thinned = new ArrayList<>(values.size() / 2 + 1);
            for (int i = 0; i < values.size(); i += 2) {
                thinned.add(values.get(i));
            }
            values = thinned;
        }
        if (values.isEmpty()) {
            // no round value inside, a very narrow range: the ends are the ticks, or the whole numbers next to them
            final double first = Math.max(0, value(min));
            final double last = Math.max(0, value(max));
            final double firstWhole = Math.ceil(first - TOLERANCE);
            final double lastWhole = Math.floor(last + TOLERANCE);
            values = !integral || firstWhole > lastWhole ? List.of(first, last)
                    : firstWhole == lastWhole ? List.of(firstWhole) : List.of(firstWhole, lastWhole);
        }
        final List<Double> positions = new ArrayList<>(values.size());
        final List<String> labels = new ArrayList<>(values.size());
        for (double value : values) {
            positions.add(position(value));
            labels.add(NumberTexts.format(value, false, Math.abs(value)));
        }
        return new AxisTicks.Ticks(List.copyOf(positions), List.copyOf(labels));
    }

    // 0, and the round values m × 10ⁿ whose position is inside [min, max], increasing; only whole values when the
    // data are, since a tick between two whole numbers says nothing
    private List<Double> candidates(double min, double max, double[] multipliers, boolean integral) {
        final List<Double> values = new ArrayList<>();
        if (min <= TOLERANCE && max >= -TOLERANCE) {
            values.add(0.0);
        }
        for (int exponent = integral ? 0 : MIN_EXPONENT; exponent <= MAX_EXPONENT; exponent++) {
            for (double multiplier : multipliers) {
                final double value = multiplier * Math.pow(10, exponent);
                final double at = position(value);
                if (at >= min - TOLERANCE && at <= max + TOLERANCE) {
                    values.add(value);
                }
            }
        }
        return values;
    }

    // The values whose positions are at least a gap from the one kept before, from the first
    private List<Double> spaced(List<Double> values, double gap) {
        final List<Double> kept = new ArrayList<>(values.size());
        double last = Double.NEGATIVE_INFINITY;
        for (double value : values) {
            final double at = position(value);
            if (at - last >= gap - TOLERANCE) {
                kept.add(value);
                last = at;
            }
        }
        return kept;
    }
}
