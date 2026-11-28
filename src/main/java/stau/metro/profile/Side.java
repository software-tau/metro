package stau.metro.profile;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

/**
 * Which way a threshold is crossed: {@link #ABOVE} when the value is greater than the limit, {@link #BELOW} when it
 * is smaller.
 */
public enum Side {
    ABOVE, BELOW;

    public boolean isCrossedBy(double value, double limit) {
        return this == ABOVE ? value > limit : value < limit;
    }

    public @NotNull @NonNls String operator() {
        return this == ABOVE ? ">" : "<";
    }
}
