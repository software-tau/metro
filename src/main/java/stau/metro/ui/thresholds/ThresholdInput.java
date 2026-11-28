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
import java.text.NumberFormat;
import java.text.ParsePosition;
import java.util.List;

/// What the threshold editor accepts as a value: reading and writing the numbers in the language of the plugin, which
/// values a metric allows, and whether a warning and an error contradict each other. It has no Swing, so it can be tested
/// alone.
final class ThresholdInput {

    private ThresholdInput() {
    }

    /** Reads the whole text with the number format of the plugin language, without grouping separators. */
    static @Nullable Double parse(String text) {
        final String trimmed = text.trim();
        final NumberFormat format = NumberFormat.getNumberInstance(StauLocale.current());
        format.setGroupingUsed(false);
        final ParsePosition position = new ParsePosition(0);
        final Number number = trimmed.isEmpty() ? null : format.parse(trimmed, position);
        if (number == null || position.getIndex() != trimmed.length() || !Double.isFinite(number.doubleValue())) {
            return null;
        }
        return number.doubleValue();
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

    /// Whether, on some side, the warning is not before the error: the error would come first or together with it.
    static boolean isIncoherent(List<Limit> limits) {
        for (Side side : Side.values()) {
            final Double warning = limitValue(limits, side, ThresholdLevel.WARNING);
            final Double error = limitValue(limits, side, ThresholdLevel.ERROR);
            if (warning != null && error != null && (side == Side.ABOVE ? error <= warning : error >= warning)) {
                return true;
            }
        }
        return false;
    }
}
