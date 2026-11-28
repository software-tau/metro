package stau.metro.catalog;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Reference thresholds of a metric: crossing {@code warn} deserves a look, crossing {@code error} deserves action.
 * Either level may be missing when the literature supports only one. Ratios are fractions (0.2 = 20 %).
 */
public record Thresholds(@Nullable Double warn, @Nullable Double error) {

    public Thresholds {
        if (warn == null && error == null) {
            throw new IllegalArgumentException("A threshold needs a warning or an error level");
        }
    }

    public static @NotNull Thresholds of(double warn, double error) {
        return new Thresholds(warn, error);
    }

    public static @NotNull Thresholds warnOnly(double warn) {
        return new Thresholds(warn, null);
    }

    public static @NotNull Thresholds errorOnly(double error) {
        return new Thresholds(null, error);
    }
}
