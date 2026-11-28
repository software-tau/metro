package stau.metro.i18n;

import stau.metro.core.Metric;

import java.text.NumberFormat;
import java.util.Locale;

/// Formats metric values for the user interface, in the locale of the plugin.
public final class MetricValueFormat {

    private MetricValueFormat() {
    }

    public static String format(Metric metric, Double value) {
        return format(metric, value, false);
    }

    /// The value as the results table shows it: an integer for a sum, or for an integer value of a metric without
    /// aggregation; two decimals otherwise; a ratio as a percentage.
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
        return switch (metric.getAggregation()) {
            case SUM -> average
                    ? twoDecimals(locale).format(value.doubleValue())
                    : NumberFormat.getIntegerInstance(locale).format(value.longValue());
            case NONE -> value == Math.rint(value) && !average
                    ? NumberFormat.getIntegerInstance(locale).format(value.longValue())
                    : twoDecimals(locale).format(value);
            case AVERAGE -> twoDecimals(locale).format(value);
            case RATIO -> twoDecimals(locale).format(value * 100.0) + '%';
        };
    }

    private static NumberFormat twoDecimals(Locale locale) {
        final NumberFormat numberFormatter = NumberFormat.getNumberInstance(locale);
        numberFormatter.setMaximumFractionDigits(2);
        numberFormatter.setMinimumFractionDigits(2);
        return numberFormatter;
    }
}
