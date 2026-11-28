package stau.metro.core;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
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
}
