package stau.metro.metrics.interfaces;

import com.intellij.psi.PsiClass;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.core.MetricComputation;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;
import stau.metro.metrics.dependency.DependencyMap;
import stau.metro.metrics.dependency.TypeDependencyCalculator;
import stau.metro.metrics.dependency.TypeDependencyCalculator.TypeKind;
import stau.metro.metrics.classes.CommentLinesOfCodeTypeCalculator;
import stau.metro.metrics.classes.CommentRatioTypeCalculator;
import stau.metro.metrics.classes.JavadocLinesOfCodeTypeCalculator;
import stau.metro.metrics.classes.LinesOfCodeTypeCalculator;
import stau.metro.metrics.classes.NumTypeParametersTypeCalculator;
import stau.metro.metrics.classes.PercentMethodsJavadocedTypeCalculator;
import stau.metro.metrics.classes.SourceLinesOfCodeTypeCalculator;
import stau.metro.metrics.classes.TodoCommentCountTypeCalculator;
import stau.metro.metrics.classes.TrueCommentRatioTypeCalculator;
import stau.metro.metrics.psi.ClassTraits;

import java.util.List;
import java.util.function.Function;
import java.util.function.ToIntBiFunction;

import static stau.metro.core.Aggregation.NONE;
import static stau.metro.core.Aggregation.RATIO;
import static stau.metro.core.Aggregation.SUM;

/**
 * The interface metrics, in the order they are registered. One constant per metric.
 */
public final class InterfaceMetrics {

    public static final MetricDefinition ADJUSTED_LEVEL_ORDER =
            dependencyMetric("interface.adjusted-level-order", DependencyMap::calculateAdjustedLevelOrder);

    public static final MetricDefinition COMMENT_LINES_OF_CODE =
            define("interface.cloc", SUM, m -> new CommentLinesOfCodeTypeCalculator(ClassTraits::isMeasuredInterface));

    public static final MetricDefinition COMMENT_RATIO =
            define("interface.comment-ratio", RATIO, m -> new CommentRatioTypeCalculator(ClassTraits::isMeasuredInterface));

    public static final MetricDefinition COUPLING_BETWEEN_OBJECTS =
            dependencyMetric("interface.cbo", TypeDependencyCalculator::coupling);

    public static final MetricDefinition INTERFACE_SIZE_ATTRIBUTES =
            define("interface.isa", SUM, m -> new InterfaceSizeAttributesCalculator());

    public static final MetricDefinition INTERFACE_SIZE_OPERATIONS_ATTRIBUTES =
            define("interface.isoa", SUM, m -> new InterfaceSizeOperationsAttributesCalculator());

    public static final MetricDefinition INTERFACE_SIZE_OPERATIONS =
            define("interface.iso", SUM, m -> new InterfaceSizeOperationsCalculator());

    public static final MetricDefinition JAVADOC_LINES_OF_CODE =
            define("interface.jloc", SUM, m -> new JavadocLinesOfCodeTypeCalculator(ClassTraits::isMeasuredInterface));

    public static final MetricDefinition LEVEL_ORDER =
            dependencyMetric("interface.level-order", DependencyMap::calculateLevelOrder);

    public static final MetricDefinition LINES_OF_CODE =
            define("interface.loc", SUM, m -> new LinesOfCodeTypeCalculator(ClassTraits::isMeasuredInterface));

    public static final MetricDefinition NUM_COMMANDS =
            define("interface.commands", SUM, m -> new NumCommandsInterfaceCalculator());

    public static final MetricDefinition NUM_CYCLIC_DEPENDENCIES =
            dependencyMetric("interface.cyclic-dependencies", (map, aType) ->
                            // the component includes the interface itself, which is not a cycle
                            map.calculateStronglyConnectedComponents(aType).size() - 1);

    public static final MetricDefinition NUM_DEPENDENCIES =
            dependencyMetric("interface.dependencies", (map, aType) -> map.calculateDependencies(aType).size());

    public static final MetricDefinition NUM_DEPENDENTS =
            dependencyMetric("interface.dependents", (map, aType) -> map.calculateDependents(aType).size());

    public static final MetricDefinition NUM_IMPLEMENTATIONS =
            define("interface.implementations", NONE, m -> new NumImplementationsCalculator());

    public static final MetricDefinition NUM_PACKAGE_DEPENDENCIES =
            dependencyMetric("interface.package-dependencies",
                (map, aType) -> map.calculatePackageDependencies(aType).size());

    public static final MetricDefinition NUM_PACKAGE_DEPENDENTS =
            dependencyMetric("interface.dependent-packages",
                (map, aType) -> map.calculatePackageDependents(aType).size());

    public static final MetricDefinition NUM_QUERIES =
            define("interface.queries", SUM, m -> new NumQueriesInterfaceCalculator());

    public static final MetricDefinition NUM_SUBINTERFACES =
            define("interface.subinterfaces", NONE, m -> new NumSubinterfacesCalculator());

    public static final MetricDefinition NUM_TRANSITIVE_DEPENDENCIES =
            dependencyMetric("interface.transitive-dependencies", DependencyMap::calculateTransitiveDependencies);

    public static final MetricDefinition NUM_TRANSITIVE_DEPENDENTS =
            dependencyMetric("interface.transitive-dependents", DependencyMap::calculateTransitiveDependents);

    public static final MetricDefinition NUM_TYPE_PARAMETERS =
            define("interface.type-parameters", NONE, m -> new NumTypeParametersTypeCalculator(ClassTraits::isMeasuredInterface));

    public static final MetricDefinition PERCENT_FIELDS_JAVADOCED =
            define("interface.javadoc-field-coverage", RATIO, m -> new PercentFieldsJavadocedInterfaceCalculator());

    public static final MetricDefinition PERCENT_METHODS_JAVADOCED =
            define("interface.javadoc-method-coverage", RATIO, m -> new PercentMethodsJavadocedTypeCalculator(ClassTraits::isMeasuredInterface));

    public static final MetricDefinition SOURCE_LINES_OF_CODE =
            define("interface.ncloc", SUM, m -> new SourceLinesOfCodeTypeCalculator(ClassTraits::isMeasuredInterface));

    public static final MetricDefinition TODO_COMMENT_COUNT =
            define("interface.todo-comments", SUM, m -> new TodoCommentCountTypeCalculator(ClassTraits::isMeasuredInterface));

    public static final MetricDefinition TRUE_COMMENT_RATIO =
            define("interface.true-comment-ratio", RATIO, m -> new TrueCommentRatioTypeCalculator(ClassTraits::isMeasuredInterface));

    public static final List<MetricDefinition> ALL = List.of(
            ADJUSTED_LEVEL_ORDER, COMMENT_LINES_OF_CODE, COMMENT_RATIO, COUPLING_BETWEEN_OBJECTS,
            INTERFACE_SIZE_ATTRIBUTES, INTERFACE_SIZE_OPERATIONS_ATTRIBUTES, INTERFACE_SIZE_OPERATIONS,
            JAVADOC_LINES_OF_CODE, LEVEL_ORDER, LINES_OF_CODE, NUM_COMMANDS, NUM_CYCLIC_DEPENDENCIES, NUM_DEPENDENCIES,
            NUM_DEPENDENTS, NUM_IMPLEMENTATIONS, NUM_PACKAGE_DEPENDENCIES, NUM_PACKAGE_DEPENDENTS, NUM_QUERIES,
            NUM_SUBINTERFACES, NUM_TRANSITIVE_DEPENDENCIES, NUM_TRANSITIVE_DEPENDENTS, NUM_TYPE_PARAMETERS,
            PERCENT_FIELDS_JAVADOCED, PERCENT_METHODS_JAVADOCED, SOURCE_LINES_OF_CODE, TODO_COMMENT_COUNT,
            TRUE_COMMENT_RATIO);

    private static MetricDefinition dependencyMetric(String id, ToIntBiFunction<DependencyMap, PsiClass> query) {
        return define(id, NONE, m -> new TypeDependencyCalculator(TypeKind.INTERFACE, query))
                .requiring(DependencyMap.INPUT);
    }

    private static MetricDefinition define(String id, Aggregation aggregation,
            Function<? super Metric, ? extends MetricComputation> factory) {
        return MetricDefinition.define(id, MetricLevel.INTERFACE, aggregation, factory);
    }

    private InterfaceMetrics() {
    }
}
