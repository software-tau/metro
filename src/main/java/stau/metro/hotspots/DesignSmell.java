package stau.metro.hotspots;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/// A design problem that several metrics of an element show together, by the detection strategies of Lanza and
/// Marinescu (_Object-Oriented Metrics in Practice_). The limits are those of the book, whatever the thresholds of the
/// profile, and the help of the **Design smells** profile states the same rules.
///
/// The rule of a smell is data: the texts, the finder ([SmellFinder]) and the tests read the same one. The constants
/// are in the order in which the smells of an element are listed.
public enum DesignSmell {
    GOD_CLASS("god-class", List.of(
            new Condition(ClassMetrics.ACCESS_TO_FOREIGN_DATA, Comparison.ABOVE, 5),
            new Condition(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, Comparison.AT_LEAST, 47),
            new Condition(ClassMetrics.TIGHT_CLASS_COHESION, Comparison.BELOW, 0.33))),
    FEATURE_ENVY("feature-envy", List.of(
            new Condition(MethodMetrics.ACCESS_TO_FOREIGN_DATA, Comparison.ABOVE, 5),
            new Condition(MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, Comparison.BELOW, 0.33),
            new Condition(MethodMetrics.FOREIGN_DATA_PROVIDERS, Comparison.AT_MOST, 5))),
    BRAIN_METHOD("brain-method", List.of(
            new Condition(MethodMetrics.LINES_OF_CODE, Comparison.ABOVE, 65),
            new Condition(MethodMetrics.CYCLOMATIC_COMPLEXITY, Comparison.AT_LEAST, 4),
            new Condition(MethodMetrics.NESTING_DEPTH, Comparison.AT_LEAST, 3),
            new Condition(MethodMetrics.NUM_ACCESSED_VARIABLES, Comparison.ABOVE, 7))),
    INTENSIVE_COUPLING("intensive-coupling", List.of(
            new Condition(MethodMetrics.COUPLING_INTENSITY, Comparison.ABOVE, 7),
            new Condition(MethodMetrics.COUPLING_DISPERSION, Comparison.BELOW, 0.5),
            new Condition(MethodMetrics.NESTING_DEPTH, Comparison.ABOVE, 1)), List.of(
            new Condition(MethodMetrics.COUPLING_INTENSITY, Comparison.ABOVE, 5),
            new Condition(MethodMetrics.COUPLING_DISPERSION, Comparison.BELOW, 0.25),
            new Condition(MethodMetrics.NESTING_DEPTH, Comparison.ABOVE, 1))),
    DISPERSED_COUPLING("dispersed-coupling", List.of(
            new Condition(MethodMetrics.COUPLING_INTENSITY, Comparison.ABOVE, 7),
            new Condition(MethodMetrics.COUPLING_DISPERSION, Comparison.AT_LEAST, 0.5),
            new Condition(MethodMetrics.NESTING_DEPTH, Comparison.ABOVE, 1)));

    /// How a value compares with the limit of a condition.
    public enum Comparison {
        ABOVE(">"), AT_LEAST("≥"), BELOW("<"), AT_MOST("≤");

        private final String operator;

        Comparison(@NonNls String operator) {
            this.operator = operator;
        }

        public @NotNull @NonNls String operator() {
            return operator;
        }
    }

    /// What a value of a metric has to be, in the units of its values: a fraction for a ratio.
    public record Condition(@NotNull Metric metric, @NotNull Comparison comparison, double limit) {

        /// Whether the value meets the condition; one that is not a number never does.
        public boolean isMetBy(double value) {
            return switch (comparison) {
                case ABOVE -> value > limit;
                case AT_LEAST -> value >= limit;
                case BELOW -> value < limit;
                case AT_MOST -> value <= limit;
            };
        }
    }

    private final String id;
    private final List<List<Condition>> alternatives;

    DesignSmell(@NonNls String id, List<Condition> rule) {
        this.id = id;
        alternatives = List.of(rule);
    }

    DesignSmell(@NonNls String id, List<Condition> rule, List<Condition> otherwise) {
        this.id = id;
        alternatives = List.of(rule, otherwise);
    }

    /// The stable identifier of the smell, for the exports: it never changes once released.
    public @NotNull @NonNls String id() {
        return id;
    }

    /// The level of the elements that can have it, that of every metric of its rule.
    public @NotNull MetricLevel level() {
        return alternatives.get(0).get(0).metric().getLevel();
    }

    /// The rule: an element has the smell when its values meet every condition of one of these lists.
    public @NotNull List<List<Condition>> alternatives() {
        return alternatives;
    }

    /// The metrics of the rule.
    public @NotNull Set<Metric> metrics() {
        return alternatives.stream().flatMap(List::stream).map(Condition::metric)
                .collect(Collectors.toUnmodifiableSet());
    }

    /// The smells that elements of the level can have, in the order they are listed.
    static @NotNull List<DesignSmell> of(@NotNull MetricLevel level) {
        return Arrays.stream(values()).filter(smell -> smell.level() == level).toList();
    }
}
