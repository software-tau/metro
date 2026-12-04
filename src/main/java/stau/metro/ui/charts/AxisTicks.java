package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.NumberTexts;

import java.util.ArrayList;
import java.util.List;

/**
 * Round axis ticks, labelled in the language chosen for the plugin (lets-plot would always use a decimal point).
 */
public final class AxisTicks {

    private static final double[] STEPS = {1, 2, 2.5, 5, 10};
    private static final double[] INTEGRAL_STEPS = {1, 2, 5, 10};
    private static final double TOLERANCE = 1e-9;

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
            labels.add(NumberTexts.format(value, percent, step));
        }
        return new Ticks(List.copyOf(values), List.copyOf(labels));
    }
}
