package stau.metro.i18n;

import stau.metro.core.Aggregation;
import stau.metro.core.Metric;

import java.text.NumberFormat;
import java.util.Locale;

/// Formats metric values for the user interface, in the locale of the plugin.
public final class MetricValueFormat {

    // the digits 0 to 9 in superscript
    private static final String SUPERSCRIPT_DIGITS = "\u2070\u00b9\u00b2\u00b3\u2074\u2075\u2076\u2077\u2078\u2079";

    private MetricValueFormat() {
    }

    public static String format(Metric metric, Double value) {
        return format(metric, value, false);
    }

    /// The value as the results table shows it: an integer for a sum, or for an integer value of a metric without
    /// aggregation; two decimals otherwise; a ratio as a percentage. The value at which a metric saturates
    /// ([Metric#getSaturation()]), or above it, is shown as more than it: `>10⁹`.
    ///
    /// @param average two decimals even for a sum or an integer value: for an average over the elements (the summary
    ///                rows), and for a threshold with decimals (`ThresholdTexts.formatLimit`)
    public static String format(Metric metric, Double value, boolean average) {
        if (value == null) {
            return "";
        }
        final Locale locale = StauLocale.current();
        if (!Double.isFinite(value)) {
            // the NaN and infinity symbols of the locale, without the integer, decimal or percent treatment
            return NumberFormat.getNumberInstance(locale).format(value);
        }
        final Double saturation = metric.getSaturation();
        if (saturation != null && value >= saturation) {
            return '>' + saturationText(saturation, locale);
        }
        return switch (metric.getAggregation()) {
            case SUM -> average
                    ? twoDecimals(locale).format(value.doubleValue())
                    : NumberFormat.getIntegerInstance(locale).format(value.longValue());
            case NONE -> value == Math.rint(value) && !average
                    ? NumberFormat.getIntegerInstance(locale).format(value.longValue())
                    : twoDecimals(locale).format(value);
            case AVERAGE -> twoDecimals(locale).format(value);
            case RATIO -> NumberTexts.percent(twoDecimals(locale).format(value * 100.0));
        };
    }

    /// The value as a sentence, a hint or a label says it. It is the one of the table, without the zeros at the end of a
    /// percentage: `5%` and `5.3%`, where a column has `5.00%` and `5.30%` so that its numbers line up.
    public static String formatInText(Metric metric, Double value) {
        return formatInText(metric, value, false);
    }

    /// @param average as in [#format(Metric, Double, boolean)]
    public static String formatInText(Metric metric, Double value, boolean average) {
        final Double saturation = metric.getSaturation();
        if (value == null || !Double.isFinite(value) || metric.getAggregation() != Aggregation.RATIO
                || saturation != null && value >= saturation) {
            return format(metric, value, average);
        }
        final NumberFormat upToTwoDecimals = twoDecimals(StauLocale.current());
        upToTwoDecimals.setMinimumFractionDigits(0);
        return NumberTexts.percent(upToTwoDecimals.format(value * 100.0));
    }

    /// A power of ten as `10` with the exponent in superscript (`10⁹`), any other value as an integer of the locale.
    static String saturationText(double saturation, Locale locale) {
        final long whole = (long) saturation;
        int exponent = 0;
        long power = 1;
        while (power < whole && power <= Long.MAX_VALUE / 10) {
            power *= 10;
            exponent++;
        }
        if (whole != saturation || power != whole || exponent < 2) {
            return NumberFormat.getIntegerInstance(locale).format(whole);
        }
        final StringBuilder text = new StringBuilder("10");
        for (final char digit : Integer.toString(exponent).toCharArray()) {
            text.append(SUPERSCRIPT_DIGITS.charAt(digit - '0'));
        }
        return text.toString();
    }

    private static NumberFormat twoDecimals(Locale locale) {
        final NumberFormat numberFormatter = NumberFormat.getNumberInstance(locale);
        numberFormatter.setMaximumFractionDigits(2);
        numberFormatter.setMinimumFractionDigits(2);
        return numberFormatter;
    }
}
