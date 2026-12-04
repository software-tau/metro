package stau.metro.core;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetricNamesBundle;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/// A metric declared as data: its id, level, aggregation, recursive flag, saturation and the factory of its
/// computation. It is the only [Metric] implementation in the plugin.
///
/// A definition is immutable: [#requiring], [#recursive] and [#saturatingAt] return a modified copy, so a constant is
/// declared in one expression, for example `define(...).requiring(DependencyMap.INPUT).recursive()`. Two definitions
/// are equal when their ids are equal, whatever else differs. The display name and the abbreviation are read from
/// `MetricNamesBundle` at each call, so they follow the language of the plugin.
public final class MetricDefinition implements Metric {

    private final String id;
    private final MetricLevel level;
    private final Aggregation aggregation;
    private final boolean recursive;
    private final Function<? super Metric, ? extends MetricComputation> computationFactory;
    private final List<RunInput<?>> inputs;
    private final @Nullable Double saturation;

    private MetricDefinition(String id, MetricLevel level, Aggregation aggregation, boolean recursive,
                             Function<? super Metric, ? extends MetricComputation> computationFactory,
                             List<RunInput<?>> inputs, @Nullable Double saturation) {
        this.id = Objects.requireNonNull(id);
        this.level = Objects.requireNonNull(level);
        this.aggregation = Objects.requireNonNull(aggregation);
        this.recursive = recursive;
        this.computationFactory = Objects.requireNonNull(computationFactory);
        this.inputs = List.copyOf(inputs);
        this.saturation = saturation;
    }

    /// Declares a metric with no inputs and not recursive.
    ///
    /// @param id                 in the form `<level>.<name>` (see [Metric#getId()]); it never changes once released
    /// @param computationFactory creates the computation from the metric, once per run (see
    ///                           [Metric#createComputation()]); it may return any form of [MetricComputation]
    public static MetricDefinition define(
            @NonNls @NotNull String id, @NotNull MetricLevel level, @NotNull Aggregation aggregation,
            @NotNull Function<? super Metric, ? extends MetricComputation> computationFactory) {
        return new MetricDefinition(id, level, aggregation, false, computationFactory, List.of(), null);
    }

    /// A copy of this definition that also declares these inputs (see [Metric#getInputs()]): the runner computes them
    /// before the traversal, outside any read action, whatever form the computation has. Use it for an expensive
    /// input such as `DependencyMap.INPUT`; the others are read lazily with [RunContext#get] and are not declared.
    /// The order of the first declaration is kept and repeats are dropped.
    public MetricDefinition requiring(@NotNull RunInput<?>... more) {
        final List<RunInput<?>> all = new ArrayList<>(inputs);
        for (final RunInput<?> input : more) {
            if (!all.contains(input)) {
                all.add(input);
            }
        }
        return new MetricDefinition(id, level, aggregation, recursive, computationFactory, all, saturation);
    }

    /// A copy of this definition whose [#isRecursive()] is true.
    ///
    /// @throws IllegalStateException if this is not a package metric with a [Aggregation#SUM] or [Aggregation#RATIO]
    ///                               aggregation
    public MetricDefinition recursive() {
        if (level != MetricLevel.PACKAGE || aggregation != Aggregation.SUM && aggregation != Aggregation.RATIO) {
            throw new IllegalStateException(id + " cannot be recursive: only package sums and ratios can");
        }
        return new MetricDefinition(id, level, aggregation, true, computationFactory, inputs, saturation);
    }

    /// A copy of this definition whose computation saturates at the value (see [Metric#getSaturation()]).
    ///
    /// @throws IllegalStateException if this is not a metric without aggregation ([Aggregation#NONE]), the only kind
    ///                               whose values are never added up
    public MetricDefinition saturatingAt(double value) {
        if (aggregation != Aggregation.NONE) {
            throw new IllegalStateException(id + " cannot saturate: only metrics without aggregation can");
        }
        return new MetricDefinition(id, level, aggregation, recursive, computationFactory, inputs, value);
    }

    @NonNls
    @NotNull
    @Override
    public String getId() {
        return id;
    }

    @NotNull
    @Override
    public String getDisplayName() {
        return MetricNamesBundle.message(id + ".name");
    }

    @NotNull
    @Override
    public String getAbbreviation() {
        return MetricNamesBundle.message(id + ".abbreviation");
    }

    @NotNull
    @Override
    public MetricLevel getLevel() {
        return level;
    }

    @NotNull
    @Override
    public Aggregation getAggregation() {
        return aggregation;
    }

    @Override
    public boolean isRecursive() {
        return recursive;
    }

    @NotNull
    @Override
    public MetricComputation createComputation() {
        return computationFactory.apply(this);
    }

    @NotNull
    @Override
    public List<RunInput<?>> getInputs() {
        return inputs;
    }

    @Nullable
    @Override
    public Double getSaturation() {
        return saturation;
    }

    @Override
    public boolean equals(Object obj) {
        return this == obj || obj instanceof MetricDefinition other && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return id;
    }
}
