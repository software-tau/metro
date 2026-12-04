package stau.metro.core;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public interface Metric {

    Metric[] EMPTY_ARRAY = {};

    @NonNls
    @NotNull
    String getId();

    @NotNull
    String getDisplayName();

    @NotNull
    String getAbbreviation();

    @NotNull
    MetricLevel getLevel();

    @NotNull
    Aggregation getAggregation();

    boolean isRecursive();

    @NotNull
    MetricComputation createComputation();

    @NotNull
    default List<RunInput<?>> getInputs() {
        return List.of();
    }

    /// The value at which the computation of the metric saturates, or `null` if it has none: a value equal to it
    /// stands for that value or more, and the interface shows it as such (`>10⁹`).
    @Nullable
    default Double getSaturation() {
        return null;
    }
}
