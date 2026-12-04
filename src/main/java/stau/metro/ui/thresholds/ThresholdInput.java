package stau.metro.ui.thresholds;

import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;

import java.math.BigDecimal;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.regex.Pattern;

/// What the threshold editor accepts as a value: reading and writing the numbers in the language of the plugin, which
/// values a metric allows, and whether a warning and an error contradict each other. It has no Swing, so it can be tested
/// alone.
final class ThresholdInput {

    private ThresholdInput() {
    }

    // An optional minus sign, then digits with at most one separator, which is either a dot or a comma
    private static final Pattern NUMBER = Pattern.compile("-?(\\d+([.,]\\d*)?|[.,]\\d+)");
    // A separator followed by exactly three digits, after one to three digits that do not start with a zero
    private static final Pattern LOOKS_GROUPED = Pattern.compile("-?[1-9]\\d{0,2}[.,]\\d{3}");

    /**
     * Reads the whole text as a number. Both the dot and the comma are decimal separators in every language, so that a
     * value pasted from the other one is understood. Grouping separators are not accepted: a text with two separators
     * is rejected, and so is one that the plugin language would write as a thousand ({@code 1.000} in Spanish,
     * {@code 1,000} in English), because it could be read either way.
     */
    static @Nullable Double parse(String text) {
        final String trimmed = text.trim();
        if (!NUMBER.matcher(trimmed).matches() || isGrouped(trimmed)) {
            return null;
        }
        final double number = Double.parseDouble(trimmed.replace(',', '.'));
        return Double.isFinite(number) ? number : null;
    }

    private static boolean isGrouped(String text) {
        final char grouping = DecimalFormatSymbols.getInstance(StauLocale.current()).getGroupingSeparator();
        return LOOKS_GROUPED.matcher(text).matches() && text.indexOf(grouping) >= 0;
    }

    // Neither a count nor a ratio can be negative; a ratio may exceed 100 % (True comment ratio)
    static boolean isAllowed(Metric metric, double value) {
        return switch (metric.getAggregation()) {
            case SUM, RATIO -> value >= 0;
            case AVERAGE, NONE -> true;
        };
    }

    static @Nullable Double parseAllowed(Metric metric, String text) {
        final Double value = parse(text);
        return value != null && isAllowed(metric, value) ? value : null;
    }

    @PropertyKey(resourceBundle = MetroBundle.BUNDLE)
    static String invalidKey(Metric metric, String text) {
        if (parse(text) == null) {
            return "threshold.editor.invalid.number";
        }
        return isRatio(metric) ? "threshold.editor.invalid.ratio" : "threshold.editor.invalid.count";
    }

    // The language of the plugin, with every decimal the value needs and no grouping
    static String formatNumber(double value) {
        final String plain = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
        final char decimalSeparator = DecimalFormatSymbols.getInstance(StauLocale.current()).getDecimalSeparator();
        return plain.replace('.', decimalSeparator);
    }

    static boolean isRatio(Metric metric) {
        return metric.getAggregation() == Aggregation.RATIO;
    }

    // Through BigDecimal, so that 0.07 gives 7 and not 7.000000000000001
    static double toPercent(double fraction) {
        return BigDecimal.valueOf(fraction).movePointRight(2).doubleValue();
    }

    private static @Nullable Double limitValue(List<Limit> limits, Side side, ThresholdLevel level) {
        for (Limit limit : limits) {
            if (limit.side() == side && limit.level() == level) {
                return limit.value();
            }
        }
        return null;
    }

    /**
     * The first way in which the limits contradict each other, or null. On each side the error must be stricter than the
     * warning; and no limit above may be lower than a limit below, since then every value is flagged (a value equal to
     * both is not).
     */
    static @Nullable Incoherence incoherence(List<Limit> limits) {
        for (Side side : Side.values()) {
            final Double warning = limitValue(limits, side, ThresholdLevel.WARNING);
            final Double error = limitValue(limits, side, ThresholdLevel.ERROR);
            if (warning != null && error != null && (side == Side.ABOVE ? error <= warning : error >= warning)) {
                return side == Side.ABOVE ? Incoherence.ABOVE_ERROR_NOT_ABOVE_WARNING
                        : Incoherence.BELOW_ERROR_NOT_BELOW_WARNING;
            }
        }
        double lowestAbove = Double.POSITIVE_INFINITY;
        double highestBelow = Double.NEGATIVE_INFINITY;
        for (Limit limit : limits) {
            if (limit.side() == Side.ABOVE) {
                lowestAbove = Math.min(lowestAbove, limit.value());
            } else {
                highestBelow = Math.max(highestBelow, limit.value());
            }
        }
        return highestBelow > lowestAbove ? Incoherence.EVERY_VALUE_FLAGGED : null;
    }
}
