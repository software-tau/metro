package stau.metro.testutil;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.core.MetricComputation;
import stau.metro.core.MetricLevel;
import stau.metro.core.RunInput;

import java.util.List;
import java.util.function.Supplier;

/// A [Metric] that a test declares in a line: a sum, not recursive, whose computation and inputs are optional. Two
/// instances are never equal (identity), as the results are indexed by the instance. Without a computation,
/// [#createComputation()] throws [UnsupportedOperationException].
public class TestMetric implements Metric {

    private final String id;
    private final String displayName;
    private final String abbreviation;
    private final MetricLevel level;
    private Supplier<MetricComputation> computation;
    private List<RunInput<?>> inputs = List.of();

    public TestMetric(String id, String displayName, String abbreviation, MetricLevel level) {
        this.id = id;
        this.displayName = displayName;
        this.abbreviation = abbreviation;
        this.level = level;
    }

    /// A metric of the given level that is in no catalog concept, as a third-party provider could register
    /// ("Other" aspect).
    public static TestMetric outsideCatalog(MetricLevel level) {
        return new TestMetric("NotInCatalog", "Not in catalog", "NIC", level);
    }

    public TestMetric computation(Supplier<MetricComputation> computation) {
        this.computation = computation;
        return this;
    }

    public TestMetric inputs(RunInput<?>... inputs) {
        this.inputs = List.of(inputs);
        return this;
    }

    @Override
    public @NotNull String getId() {
        return id;
    }

    @Override
    public @NotNull String getDisplayName() {
        return displayName;
    }

    @Override
    public @NotNull String getAbbreviation() {
        return abbreviation;
    }

    @Override
    public @NotNull MetricLevel getLevel() {
        return level;
    }

    @Override
    public @NotNull Aggregation getAggregation() {
        return Aggregation.SUM;
    }

    @Override
    public boolean isRecursive() {
        return false;
    }

    @Override
    public @NotNull List<RunInput<?>> getInputs() {
        return inputs;
    }

    @Override
    public @NotNull MetricComputation createComputation() {
        if (computation == null) {
            throw new UnsupportedOperationException();
        }
        return computation.get();
    }
}
