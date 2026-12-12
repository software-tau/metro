package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.core.MetricComputation;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;
import stau.metro.metrics.complexity.HalsteadVisitor;
import stau.metro.metrics.complexity.PathCount;
import stau.metro.metrics.dependency.DependencyMap;
import stau.metro.metrics.dependency.TypeDependencyCalculator;
import stau.metro.metrics.dependency.TypeDependencyCalculator.TypeKind;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.CodeSmells;

import java.util.List;
import java.util.function.Function;
import java.util.function.ToIntBiFunction;

import static stau.metro.core.Aggregation.AVERAGE;
import static stau.metro.core.Aggregation.NONE;
import static stau.metro.core.Aggregation.RATIO;
import static stau.metro.core.Aggregation.SUM;

/**
 * The class metrics, in the order they are registered. One constant per metric.
 */
public final class ClassMetrics {

    public static final MetricDefinition ACCESS_TO_FOREIGN_DATA =
            define("class.atfd", NONE, m -> new AccessToForeignDataClassCalculator());

    public static final MetricDefinition ADJUSTED_LEVEL_ORDER =
            dependencyMetric("class.adjusted-level-order", DependencyMap::calculateAdjustedLevelOrder);

    public static final MetricDefinition AVERAGE_COGNITIVE_COMPLEXITY =
            define("class.cognitive-avg", AVERAGE, m -> new AverageCognitiveComplexityClassCalculator());

    public static final MetricDefinition AVERAGE_MAINTAINABILITY_INDEX =
            define("class.mi-avg", AVERAGE, m -> new MaintainabilityIndexClassCalculator(true));

    public static final MetricDefinition AVERAGE_OPERATION_COMPLEXITY =
            define("class.ocavg", AVERAGE, m -> new AverageOperationComplexityCalculator());

    public static final MetricDefinition AVERAGE_OPERATION_PARAMETERS =
            define("class.opavg", AVERAGE, m -> new AverageOperationParametersCalculator());

    public static final MetricDefinition AVERAGE_OPERATION_SIZE =
            define("class.osavg", AVERAGE, m -> new AverageOperationSizeCalculator());

    public static final MetricDefinition CLASS_SIZE_ATTRIBUTES =
            define("class.csa", SUM, m -> new ClassSizeAttributesCalculator());

    public static final MetricDefinition CLASS_SIZE_OPERATIONS_ATTRIBUTES =
            define("class.csoa", SUM, m -> new ClassSizeOperationsAttributesCalculator());

    public static final MetricDefinition CLASS_SIZE_OPERATIONS =
            define("class.cso", SUM, m -> new ClassSizeOperationsCalculator());

    public static final MetricDefinition COMMENT_LINES_OF_CODE =
            define("class.cloc", SUM, m -> new CommentLinesOfCodeTypeCalculator(ClassTraits::isMeasuredClass));

    public static final MetricDefinition COMMENT_RATIO =
            define("class.comment-ratio", RATIO, m -> new CommentRatioTypeCalculator(ClassTraits::isMeasuredClass));

    public static final MetricDefinition COUPLING_BETWEEN_OBJECTS =
            dependencyMetric("class.cbo", TypeDependencyCalculator::coupling);

    /// [#COUPLING_BETWEEN_OBJECTS] counting the test classes that use the class
    public static final MetricDefinition COUPLING_BETWEEN_OBJECTS_WITH_TESTS =
            dependencyMetric("class.cbo-with-tests", TypeDependencyCalculator::couplingWithTests);

    public static final MetricDefinition DEPTH_OF_INHERITANCE =
            define("class.dit", NONE, m -> new DepthOfInheritanceCalculator());

    public static final MetricDefinition EMPTY_CATCHES =
            define("class.empty-catches", SUM, m -> new CodeSmellClassCalculator(CodeSmells::emptyCatches));

    public static final MetricDefinition HALSTEAD_BUGS =
            define("class.halstead-bugs", NONE, m -> new HalsteadClassCalculator(HalsteadVisitor::getBugs));

    public static final MetricDefinition HALSTEAD_DIFFICULTY =
            define("class.halstead-difficulty", NONE, m -> new HalsteadClassCalculator(HalsteadVisitor::getDifficulty));

    public static final MetricDefinition HALSTEAD_EFFORT =
            define("class.halstead-effort", NONE, m -> new HalsteadClassCalculator(HalsteadVisitor::getEffort));

    public static final MetricDefinition HALSTEAD_LENGTH =
            define("class.halstead-length", NONE, m -> new HalsteadClassCalculator(HalsteadVisitor::getLength));

    public static final MetricDefinition HALSTEAD_VOCABULARY =
            define("class.halstead-vocabulary", NONE, m -> new HalsteadClassCalculator(HalsteadVisitor::getVocabulary));

    public static final MetricDefinition HALSTEAD_VOLUME =
            define("class.halstead-volume", NONE, m -> new HalsteadClassCalculator(HalsteadVisitor::getVolume));

    public static final MetricDefinition JAVADOC_LINES_OF_CODE =
            define("class.jloc", SUM, m -> new JavadocLinesOfCodeTypeCalculator(ClassTraits::isMeasuredClass));

    public static final MetricDefinition LACK_OF_COHESION_OF_METHODS =
            define("class.lcom", NONE, m -> new LackOfCohesionOfMethodsClassCalculator());

    public static final MetricDefinition LACK_OF_COHESION_HENDERSON_SELLERS =
            define("class.lcom-hs", NONE,
                    m -> new AttributeCohesionClassCalculator(AttributeUses::lackOfCohesionHendersonSellers));

    public static final MetricDefinition LEVEL_ORDER =
            dependencyMetric("class.level-order", DependencyMap::calculateLevelOrder);

    public static final MetricDefinition LINES_OF_CODE =
            define("class.loc", SUM, m -> new LinesOfCodeTypeCalculator(ClassTraits::isMeasuredClass));

    public static final MetricDefinition LOG_ONLY_CATCHES =
            define("class.log-only-catches", SUM, m -> new CodeSmellClassCalculator(CodeSmells::logOnlyCatches));

    public static final MetricDefinition LOOSE_CLASS_COHESION =
            define("class.lcc", RATIO, m -> new AttributeCohesionClassCalculator(AttributeUses::looseClassCohesion));

    public static final MetricDefinition MAXIMUM_COGNITIVE_COMPLEXITY =
            define("class.cognitive-max", NONE, m -> new MaximumCognitiveComplexityClassCalculator());

    public static final MetricDefinition MAXIMUM_NPATH_COMPLEXITY =
            define("class.npath-max", NONE, m -> new MaximumNPathComplexityCalculator())
                    .saturatingAt(PathCount.CAP);

    public static final MetricDefinition MAXIMUM_OPERATION_COMPLEXITY =
            define("class.ocmax", NONE, m -> new MaximumOperationComplexityCalculator());

    public static final MetricDefinition MAXIMUM_OPERATION_SIZE =
            define("class.osmax", NONE, m -> new MaximumOperationSizeCalculator());

    public static final MetricDefinition MESSAGE_PASSING_COUPLING =
            define("class.mpc", NONE, m -> new MessagePassingCouplingClassCalculator());

    public static final MetricDefinition MINIMUM_MAINTAINABILITY_INDEX =
            define("class.mi-min", NONE, m -> new MaintainabilityIndexClassCalculator(false));

    public static final MetricDefinition MUTABLE_FIELD_RATIO =
            define("class.mutable-field-ratio", RATIO, m -> new MutableFieldRatioClassCalculator());

    public static final MetricDefinition MUTABLE_STATIC_FIELDS =
            define("class.mutable-static-fields", SUM, m -> new MutableStaticFieldsCalculator());

    public static final MetricDefinition NUM_ATTRIBUTES_ADDED =
            define("class.naac", SUM, m -> new NumAttributesAddedCalculator());

    public static final MetricDefinition NUM_ATTRIBUTES_INHERITED =
            define("class.naic", SUM, m -> new NumAttributesInheritedCalculator());

    public static final MetricDefinition NUM_CHILDREN =
            define("class.noc", NONE, m -> new NumberOfChildrenCalculator());

    public static final MetricDefinition NUM_COMMANDS =
            define("class.commands", SUM, m -> new NumCommandsClassCalculator());

    public static final MetricDefinition NUM_CONSTRUCTORS =
            define("class.constructors", SUM, m -> new NumConstructorsCalculator());

    public static final MetricDefinition NUM_CYCLIC_DEPENDENCIES =
            dependencyMetric("class.cyclic-dependencies", (map, aType) ->
                            // the component includes the class itself, which is not a cycle
                            map.calculateStronglyConnectedComponents(aType).size() - 1);

    public static final MetricDefinition NUM_DEPENDENCIES =
            dependencyMetric("class.dependencies", (map, aType) -> map.calculateDependencies(aType).size());

    public static final MetricDefinition NUM_DEPENDENTS =
            dependencyMetric("class.dependents", (map, aType) -> map.calculateDependents(aType).size());

    /// [#NUM_DEPENDENTS] counting the test classes that use the class
    public static final MetricDefinition NUM_DEPENDENTS_WITH_TESTS =
            dependencyMetric("class.dependents-with-tests",
                    (map, aType) -> map.calculateDependentsWithTests(aType).size());

    public static final MetricDefinition NUM_INNER_CLASSES =
            define("class.inner-classes", NONE, m -> new NumInnerClassesCalculator());

    public static final MetricDefinition NUM_INTERFACES_IMPLEMENTED =
            define("class.interfaces-implemented", NONE, m -> new NumInterfacesImplementedCalculator());

    public static final MetricDefinition NUM_OPERATIONS_ADDED =
            define("class.noac", SUM, m -> new NumOperationsAddedCalculator());

    public static final MetricDefinition NUM_OPERATIONS_INHERITED =
            define("class.noic", SUM, m -> new NumOperationsInheritedCalculator());

    public static final MetricDefinition NUM_OPERATIONS_OVERRIDDEN =
            define("class.nooc", SUM, m -> new NumOperationsOverriddenCalculator());

    public static final MetricDefinition NUM_PACKAGE_DEPENDENCIES =
            dependencyMetric("class.package-dependencies",
                (map, aType) -> map.calculatePackageDependencies(aType).size());

    public static final MetricDefinition NUM_PACKAGE_DEPENDENTS =
            dependencyMetric("class.dependent-packages", (map, aType) -> map.calculatePackageDependents(aType).size());

    public static final MetricDefinition NUM_QUERIES =
            define("class.queries", SUM, m -> new NumQueriesClassCalculator());

    public static final MetricDefinition NUM_STATEMENTS =
            define("class.statements", SUM, m -> new NumStatementsClassCalculator());

    public static final MetricDefinition NUM_SUBCLASSES =
            define("class.subclasses", NONE, m -> new NumSubclassesCalculator());

    public static final MetricDefinition NUM_TEST_ASSERTS =
            define("class.test-assertions", SUM, m -> new NumTestAssertsClassCalculator());

    public static final MetricDefinition NUM_TEST_METHODS =
            define("class.test-methods", SUM, m -> new NumTestMethodsClassCalculator());

    public static final MetricDefinition NUM_TRANSITIVE_DEPENDENCIES =
            dependencyMetric("class.transitive-dependencies", DependencyMap::calculateTransitiveDependencies);

    public static final MetricDefinition NUM_TRANSITIVE_DEPENDENTS =
            dependencyMetric("class.transitive-dependents", DependencyMap::calculateTransitiveDependents);

    /// [#NUM_TRANSITIVE_DEPENDENTS] counting the test classes that use the class, and the classes that use those
    public static final MetricDefinition NUM_TRANSITIVE_DEPENDENTS_WITH_TESTS =
            dependencyMetric("class.transitive-dependents-with-tests",
                    DependencyMap::calculateTransitiveDependentsWithTests);

    public static final MetricDefinition NUM_TYPE_PARAMETERS =
            define("class.type-parameters", NONE, m -> new NumTypeParametersTypeCalculator(ClassTraits::isMeasuredClass));

    public static final MetricDefinition PERCENT_FIELDS_JAVADOCED =
            define("class.javadoc-field-coverage", RATIO, m -> new PercentFieldsJavadocedClassCalculator());

    public static final MetricDefinition PERCENT_METHODS_JAVADOCED =
            define("class.javadoc-method-coverage", RATIO, m -> new PercentMethodsJavadocedTypeCalculator(ClassTraits::isMeasuredClass));

    public static final MetricDefinition RESPONSE_FOR_CLASS =
            define("class.rfc", NONE, m -> new ResponseForClassCalculator());

    public static final MetricDefinition RETHROWS_WITHOUT_CAUSE =
            define("class.rethrows-without-cause", SUM,
                    m -> new CodeSmellClassCalculator(CodeSmells::rethrowsWithoutCause));

    public static final MetricDefinition SOURCE_LINES_OF_CODE =
            define("class.ncloc", SUM, m -> new SourceLinesOfCodeTypeCalculator(ClassTraits::isMeasuredClass));

    public static final MetricDefinition TIGHT_CLASS_COHESION =
            define("class.tcc", RATIO, m -> new AttributeCohesionClassCalculator(AttributeUses::tightClassCohesion));

    public static final MetricDefinition TOTAL_COGNITIVE_COMPLEXITY =
            define("class.cognitive-total", SUM, m -> new TotalCognitiveComplexityClassCalculator());

    public static final MetricDefinition TODO_COMMENT_COUNT =
            define("class.todo-comments", SUM, m -> new TodoCommentCountTypeCalculator(ClassTraits::isMeasuredClass));

    public static final MetricDefinition TRUE_COMMENT_RATIO =
            define("class.true-comment-ratio", RATIO, m -> new TrueCommentRatioTypeCalculator(ClassTraits::isMeasuredClass));

    public static final MetricDefinition TYPE_DISPATCH =
            define("class.type-dispatch", SUM, m -> new CodeSmellClassCalculator(CodeSmells::typeDispatch));

    public static final MetricDefinition WEIGHT_OF_CLASS =
            define("class.woc", RATIO, m -> new WeightOfClassCalculator());

    public static final MetricDefinition WEIGHTED_METHOD_COMPLEXITY =
            define("class.wmc", SUM, m -> new WeightedMethodComplexityCalculator());

    public static final List<MetricDefinition> ALL = List.of(
            ACCESS_TO_FOREIGN_DATA, ADJUSTED_LEVEL_ORDER, AVERAGE_COGNITIVE_COMPLEXITY, AVERAGE_MAINTAINABILITY_INDEX,
            AVERAGE_OPERATION_COMPLEXITY, AVERAGE_OPERATION_PARAMETERS, AVERAGE_OPERATION_SIZE, CLASS_SIZE_ATTRIBUTES,
            CLASS_SIZE_OPERATIONS, CLASS_SIZE_OPERATIONS_ATTRIBUTES, COMMENT_LINES_OF_CODE, COMMENT_RATIO,
            COUPLING_BETWEEN_OBJECTS, COUPLING_BETWEEN_OBJECTS_WITH_TESTS, DEPTH_OF_INHERITANCE, EMPTY_CATCHES,
            HALSTEAD_BUGS, HALSTEAD_DIFFICULTY, HALSTEAD_EFFORT, HALSTEAD_LENGTH, HALSTEAD_VOCABULARY, HALSTEAD_VOLUME,
            JAVADOC_LINES_OF_CODE, LACK_OF_COHESION_HENDERSON_SELLERS, LACK_OF_COHESION_OF_METHODS, LEVEL_ORDER,
            LINES_OF_CODE, LOG_ONLY_CATCHES, LOOSE_CLASS_COHESION, MAXIMUM_COGNITIVE_COMPLEXITY,
            MAXIMUM_NPATH_COMPLEXITY, MAXIMUM_OPERATION_COMPLEXITY, MAXIMUM_OPERATION_SIZE, MESSAGE_PASSING_COUPLING,
            MINIMUM_MAINTAINABILITY_INDEX, MUTABLE_FIELD_RATIO, MUTABLE_STATIC_FIELDS, NUM_ATTRIBUTES_ADDED,
            NUM_ATTRIBUTES_INHERITED,
            NUM_CHILDREN, NUM_COMMANDS, NUM_CONSTRUCTORS, NUM_CYCLIC_DEPENDENCIES, NUM_DEPENDENCIES, NUM_DEPENDENTS,
            NUM_DEPENDENTS_WITH_TESTS, NUM_INNER_CLASSES, NUM_INTERFACES_IMPLEMENTED, NUM_OPERATIONS_ADDED,
            NUM_OPERATIONS_INHERITED, NUM_OPERATIONS_OVERRIDDEN, NUM_PACKAGE_DEPENDENCIES, NUM_PACKAGE_DEPENDENTS,
            NUM_QUERIES, NUM_STATEMENTS, NUM_SUBCLASSES, NUM_TEST_ASSERTS, NUM_TEST_METHODS,
            NUM_TRANSITIVE_DEPENDENCIES, NUM_TRANSITIVE_DEPENDENTS, NUM_TRANSITIVE_DEPENDENTS_WITH_TESTS,
            NUM_TYPE_PARAMETERS, PERCENT_FIELDS_JAVADOCED, PERCENT_METHODS_JAVADOCED, RESPONSE_FOR_CLASS,
            RETHROWS_WITHOUT_CAUSE, SOURCE_LINES_OF_CODE, TIGHT_CLASS_COHESION, TODO_COMMENT_COUNT,
            TOTAL_COGNITIVE_COMPLEXITY, TRUE_COMMENT_RATIO, TYPE_DISPATCH, WEIGHTED_METHOD_COMPLEXITY, WEIGHT_OF_CLASS);

    private static MetricDefinition dependencyMetric(String id, ToIntBiFunction<DependencyMap, PsiClass> query) {
        return define(id, NONE, m -> new TypeDependencyCalculator(TypeKind.CLASS, query))
                .requiring(DependencyMap.INPUT);
    }

    private static MetricDefinition define(String id, Aggregation aggregation,
            Function<? super Metric, ? extends MetricComputation> factory) {
        return MetricDefinition.define(id, MetricLevel.CLASS, aggregation, factory);
    }

    private ClassMetrics() {
    }
}
