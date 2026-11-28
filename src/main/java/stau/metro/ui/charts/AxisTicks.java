package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.StauLocale;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * Round axis ticks and the number texts of the charts, in the language chosen for the plugin (lets-plot would always
 * use a decimal point).
 */
public final class AxisTicks {

    private static final double[] STEPS = {1, 2, 2.5, 5, 10};
    private static final double[] INTEGRAL_STEPS = {1, 2, 5, 10};
    private static final double TOLERANCE = 1e-9;
    private static final int DEFAULT_DIGITS = 2;
    private static final int DEFAULT_PERCENT_DIGITS = 1;
    private static final int MAX_STEP_DIGITS = 6;

    public record Ticks(@NotNull List<Double> values, @NotNull List<String> labels) {
    }

    private AxisTicks() {
    }

    /**
     * @return the smallest round step (1, 2, 2.5 or 5 × 10ⁿ; without 2.5 and at least 1 for integral data) ≥ raw
     */
    public static double niceStep(double raw, boolean integral) {
        if (!(raw > 0) || Double.isInfinite(raw)) {
            return 1.0;
        }
        final double magnitude = Math.pow(10, Math.floor(Math.log10(raw)));
        for (double multiplier : integral ? INTEGRAL_STEPS : STEPS) {
            final double step = multiplier * magnitude;
            if (step >= raw * (1 - TOLERANCE)) {
                return integral ? Math.max(1.0, step) : step;
            }
        }
        return 10 * magnitude;
    }

    /**
     * @return about {@code target} round ticks inside [min, max], with their labels
     */
    public static @NotNull Ticks of(double min, double max, int target, boolean integral, boolean percent) {
        final List<Double> values = new ArrayList<>();
        double step = 0;
        if (max <= min) {
            values.add(min);
        } else {
            step = niceStep((max - min) / target, integral);
            final long first = (long) Math.ceil(min / step - TOLERANCE);
            final long last = (long) Math.floor(max / step + TOLERANCE);
            for (long k = first; k <= last; k++) {
                values.add(k * step);
            }
        }
        final List<String> labels = new ArrayList<>(values.size());
        for (double value : values) {
            labels.add(format(value, percent, step));
        }
        return new Ticks(List.copyOf(values), List.copyOf(labels));
    }

    /**
     * @return the value with up to two decimals, or as a percentage with up to one decimal ("12.5%")
     */
    public static @NotNull String format(double value, boolean percent) {
        return format(value, percent, percent ? DEFAULT_PERCENT_DIGITS : DEFAULT_DIGITS);
    }

    /**
     * @return the count with up to two decimals, as {@code format(count, false)}
     */
    public static @NotNull String formatCount(double count) {
        return format(count, false);
    }

    /**
     * @return the value formatted as {@link #format(double, boolean)}, but with as many fraction digits as needed to
     * represent {@code step} exactly (e.g. a step of 0.025 needs 3), so round bin edges/ticks are not misleadingly
     * rounded; never fewer than the default digits, and capped at {@value #MAX_STEP_DIGITS}
     */
    public static @NotNull String format(double value, boolean percent, double step) {
        final int digits = Math.max(percent ? DEFAULT_PERCENT_DIGITS : DEFAULT_DIGITS, stepDigits(step, percent));
        return format(value, percent, digits);
    }

    /**
     * @return the change with its sign ("+3", "-2.5"); for percentages, in percentage points ("+5 pp")
     */
    public static @NotNull String formatDelta(double delta, boolean percent) {
        final int digits = percent ? DEFAULT_PERCENT_DIGITS : DEFAULT_DIGITS;
        final String number = numberFormat(digits).format(Math.abs(percent ? delta * 100 : delta));
        final String sign = delta > 0 ? "+" : delta < 0 ? "-" : "";
        return percent ? sign + number + " pp" : sign + number;
    }

    private static String format(double value, boolean percent, int digits) {
        final String number = numberFormat(digits).format(percent ? value * 100 : value);
        return percent ? number + '%' : number;
    }

    /**
     * @return the fraction digits (capped at {@value #MAX_STEP_DIGITS}) needed to represent {@code step} exactly, as
     * it will be displayed (×100 for a percentage); 0 if {@code step} is not a positive, finite number
     */
    private static int stepDigits(double step, boolean percent) {
        final double magnitude = Math.abs(percent ? step * 100 : step);
        if (!(magnitude > 0) || Double.isInfinite(magnitude)) {
            return 0;
        }
        for (int digits = 0; digits <= MAX_STEP_DIGITS; digits++) {
            final double scaled = magnitude * Math.pow(10, digits);
            if (Math.abs(scaled - Math.rint(scaled)) < TOLERANCE * Math.max(1, scaled)) {
                return digits;
            }
        }
        return MAX_STEP_DIGITS;
    }

    private static NumberFormat numberFormat(int maxFractionDigits) {
        final NumberFormat format = NumberFormat.getNumberInstance(StauLocale.current());
        format.setMinimumFractionDigits(0);
        format.setMaximumFractionDigits(maxFractionDigits);
        return format;
    }
}
