package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;

import java.math.BigDecimal;
import java.math.RoundingMode;

/// The numbers of the exports, as plain text that does not depend on the locale: no grouping, no exponent, '.' as the
/// decimal separator.
final class ExportNumbers {

    // The decimals of a value for people to read, as in the results table
    private static final int SHOWN_DECIMALS = 2;
    // The decimals of a threshold of a ratio, as a percentage, that are kept at most
    private static final int PERCENT_LIMIT_DECIMALS = 6;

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

    /// A value for people to read next to the limit that it goes beyond: with two decimals at most (`14.24`, `33.33%`),
    /// as in the results table, or as many more as it takes to show it beyond the limit when it is that near
    /// (`20.004`, above `20`), so that no text says that 20 is above 20. A number that is not finite as [#decimal]
    /// gives it.
    ///
    /// @param limit the limit, which [#limit] gives
    /// @param ratio whether both are ratios, to give as percentages
    static @NonNls @NotNull String beyond(double value, double limit, boolean ratio) {
        if (!Double.isFinite(value)) {
            return Double.toString(value);
        }
        final BigDecimal exact = ratio ? BigDecimal.valueOf(value).movePointRight(2) : BigDecimal.valueOf(value);
        final BigDecimal shownLimit = shownLimit(limit, ratio);
        final int side = exact.compareTo(shownLimit);
        BigDecimal shown = exact.setScale(SHOWN_DECIMALS, RoundingMode.HALF_UP);
        for (int decimals = SHOWN_DECIMALS + 1; shown.compareTo(shownLimit) != side; decimals++) {
            // with all its decimals it is the exact value, which is on its side of the limit
            shown = exact.setScale(decimals, RoundingMode.HALF_UP);
        }
        return text(shown, ratio);
    }

    /// The limit that a value goes beyond, for people to read, with all the decimals that it was given in the profile.
    ///
    /// @param ratio whether it is a ratio, to give as a percentage
    static @NonNls @NotNull String limit(double limit, boolean ratio) {
        return text(shownLimit(limit, ratio), ratio);
    }

    // A percentage of the profile is kept divided by 100, which can leave digits far beyond those it was given (0.28 as
    // 0.0028000000000000004)
    private static BigDecimal shownLimit(double limit, boolean ratio) {
        final BigDecimal exact = BigDecimal.valueOf(limit);
        return ratio ? exact.movePointRight(2).setScale(PERCENT_LIMIT_DECIMALS, RoundingMode.HALF_UP) : exact;
    }

    private static @NonNls String text(BigDecimal shown, boolean ratio) {
        return shown.stripTrailingZeros().toPlainString() + (ratio ? "%" : "");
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
