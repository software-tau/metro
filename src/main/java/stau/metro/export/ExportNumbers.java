package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;

import java.math.BigDecimal;

/// The numbers of the exports, as plain text that does not depend on the locale: no grouping, no exponent, '.' as the
/// decimal separator.
final class ExportNumbers {

    private ExportNumbers() {
    }

    /// The value of a metric: a whole number for a count (or a whole value of a metric that is not combined), and the
    /// shortest plain decimal otherwise. A value that is not finite is `NaN`, `Infinity` or `-Infinity`.
    static @NonNls @NotNull String value(@NotNull Metric metric, double value) {
        if (!Double.isFinite(value)) {
            return Double.toString(value);
        }
        final Aggregation aggregation = metric.getAggregation();
        if (aggregation == Aggregation.SUM || aggregation == Aggregation.NONE && value == Math.rint(value)) {
            return new BigDecimal(value).toBigInteger().toString();
        }
        return decimal(value);
    }

    /// Any other number, as the shortest plain decimal; a number that is not finite is `NaN`, `Infinity` or
    /// `-Infinity`.
    static @NonNls @NotNull String decimal(double value) {
        if (!Double.isFinite(value)) {
            return Double.toString(value);
        }
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }
}
