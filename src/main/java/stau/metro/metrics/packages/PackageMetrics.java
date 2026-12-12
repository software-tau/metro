package stau.metro.metrics.packages;

import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.core.MetricComputation;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;
import stau.metro.metrics.aggregate.AverageCognitiveComplexityCalculator;
import stau.metro.metrics.aggregate.AverageCyclomaticComplexityCalculator;
import stau.metro.metrics.aggregate.ClassCountCalculator;
import stau.metro.metrics.aggregate.ClassKinds;
import stau.metro.metrics.aggregate.CommentLinesCalculator;
import stau.metro.metrics.aggregate.CommentRatioCalculator;
import stau.metro.metrics.aggregate.EncapsulationRatioCalculator;
import stau.metro.metrics.aggregate.FileMeasure;
import stau.metro.metrics.aggregate.FileMeasureCalculator;
import stau.metro.metrics.aggregate.JavadocLinesCalculator;
import stau.metro.metrics.aggregate.JavadocTarget;
import stau.metro.metrics.aggregate.MaximumCognitiveComplexityCalculator;
import stau.metro.metrics.aggregate.MethodCountCalculator;
import stau.metro.metrics.aggregate.MutableFieldRatioCalculator;
import stau.metro.metrics.aggregate.PercentJavadocedCalculator;
import stau.metro.metrics.aggregate.Rows;
import stau.metro.metrics.aggregate.TestAssertCountCalculator;
import stau.metro.metrics.aggregate.TestRatioCalculator;
import stau.metro.metrics.aggregate.TotalCognitiveComplexityCalculator;
import stau.metro.metrics.aggregate.TotalCyclomaticComplexityCalculator;
import stau.metro.metrics.aggregate.TrueCommentRatioCalculator;
import stau.metro.metrics.dependency.ClassReferenceCache;
import stau.metro.metrics.dependency.DependencyMap;
import stau.metro.metrics.psi.JUnitElements;
import stau.metro.metrics.psi.TestSources;

import java.util.List;
import java.util.function.Function;

import static stau.metro.core.Aggregation.AVERAGE;
import static stau.metro.core.Aggregation.NONE;
import static stau.metro.core.Aggregation.RATIO;
import static stau.metro.core.Aggregation.SUM;

/**
 * The package metrics, in the order they are registered. One constant per metric.
 */
public final class PackageMetrics {

    public static final MetricDefinition ABSTRACTNESS =
            define("package.a", AVERAGE, AbstractnessCalculator::new);

    public static final MetricDefinition ADJUSTED_LEVEL_ORDER =
            define("package.adjusted-level-order", NONE, m -> new PackageDependencyCalculator(m,
                            DependencyMap::calculatePackageAdjustedLevelOrder)).requiring(DependencyMap.INPUT);

    public static final MetricDefinition AFFERENT_COUPLING =
            define("package.ca", NONE, AfferentCouplingCalculator::new).requiring(DependencyMap.INPUT);

    public static final MetricDefinition AVERAGE_COGNITIVE_COMPLEXITY =
            define("package.cognitive-avg", AVERAGE, AverageCognitiveComplexityCalculator::new);

    public static final MetricDefinition AVERAGE_CYCLOMATIC_COMPLEXITY =
            define("package.cc-avg", AVERAGE, AverageCyclomaticComplexityCalculator::new);

    public static final MetricDefinition COMMENT_LINES_OF_CODE =
            define("package.cloc", SUM, CommentLinesCalculator::new);

    public static final MetricDefinition COMMENT_LINES_OF_CODE_RECURSIVE =
            define("package-recursive.cloc", SUM, CommentLinesCalculator::new).recursive();

    public static final MetricDefinition COMMENT_RATIO =
            define("package.comment-ratio", RATIO, CommentRatioCalculator::new);

    public static final MetricDefinition COMMENT_RATIO_RECURSIVE =
            define("package-recursive.comment-ratio", RATIO, CommentRatioCalculator::new).recursive();

    public static final MetricDefinition DISTANCE =
            define("package.d", AVERAGE, DistanceCalculator::new).requiring(DependencyMap.INPUT);

    public static final MetricDefinition EFFERENT_COUPLING =
            define("package.ce", NONE, EfferentCouplingCalculator::new).requiring(DependencyMap.INPUT);

    public static final MetricDefinition ENCAPSULATION_RATIO =
            define("package.encapsulation-ratio", RATIO,
                    m -> new EncapsulationRatioCalculator(m, ClassReferenceCache::isUsedOutsideItsPackage));

    public static final MetricDefinition INSTABILITY =
            define("package.i", AVERAGE, InstabilityCalculator::new).requiring(DependencyMap.INPUT);

    public static final MetricDefinition JAVADOC_LINES_OF_CODE =
            define("package.jloc", SUM, JavadocLinesCalculator::new);

    public static final MetricDefinition JAVADOC_LINES_OF_CODE_RECURSIVE =
            define("package-recursive.jloc", SUM, JavadocLinesCalculator::new).recursive();

    public static final MetricDefinition LEVEL_ORDER =
            define("package.level-order", NONE, m -> new PackageDependencyCalculator(m,
                            DependencyMap::calculatePackageLevelOrder)).requiring(DependencyMap.INPUT);

    public static final MetricDefinition LINES_OF_CODE =
            define("package.loc", SUM, m -> new FileMeasureCalculator(m, FileMeasure.LINES, file -> true));

    public static final MetricDefinition LINES_OF_CODE_RECURSIVE =
            define("package-recursive.loc", SUM,
                m -> new FileMeasureCalculator(m, FileMeasure.LINES, file -> true)).recursive();

    // Package metrics use TestSources.isProduction/isTest, module and project ones isProductionCode/isTestCode:
    // deliberate, since a file under a resource root has no package, so the two give the same files here
    public static final MetricDefinition LINES_OF_PRODUCT_CODE =
            define("package.loc-product", SUM,
                m -> new FileMeasureCalculator(m, FileMeasure.LINES, TestSources::isProduction));

    public static final MetricDefinition LINES_OF_PRODUCT_CODE_RECURSIVE =
            define("package-recursive.loc-product", SUM, m -> new FileMeasureCalculator(m, FileMeasure.LINES,
                            TestSources::isProduction)).recursive();

    public static final MetricDefinition LINES_OF_TEST_CODE =
            define("package.loc-test", SUM, m -> new FileMeasureCalculator(m, FileMeasure.LINES, TestSources::isTest));

    public static final MetricDefinition LINES_OF_TEST_CODE_RECURSIVE =
            define("package-recursive.loc-test", SUM,
                m -> new FileMeasureCalculator(m, FileMeasure.LINES, TestSources::isTest)).recursive();

    public static final MetricDefinition MUTABLE_FIELD_RATIO =
            define("package.mutable-field-ratio", RATIO, MutableFieldRatioCalculator::new);

    public static final MetricDefinition NUM_ABSTRACT_CLASSES =
            define("package.abstract-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.ABSTRACT));

    public static final MetricDefinition NUM_ABSTRACT_CLASSES_RECURSIVE =
            define("package-recursive.abstract-classes", SUM,
                m -> new ClassCountCalculator(m, ClassKinds.ABSTRACT)).recursive();

    public static final MetricDefinition NUM_ANNOTATION_CLASSES =
            define("package.annotation-interfaces", SUM, m -> new ClassCountCalculator(m, ClassKinds.ANNOTATION));

    public static final MetricDefinition NUM_ANNOTATION_CLASSES_RECURSIVE =
            define("package-recursive.annotation-interfaces", SUM,
                m -> new ClassCountCalculator(m, ClassKinds.ANNOTATION)).recursive();

    public static final MetricDefinition NUM_ANONYMOUS_CLASSES =
            define("package.anonymous-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.ANONYMOUS));

    public static final MetricDefinition NUM_CLASSES =
            define("package.classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.ALL));

    public static final MetricDefinition NUM_CLASSES_RECURSIVE =
            define("package-recursive.classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.ALL)).recursive();

    public static final MetricDefinition NUM_CONCRETE_CLASSES =
            define("package.concrete-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.CONCRETE));

    public static final MetricDefinition NUM_CONCRETE_CLASSES_RECURSIVE =
            define("package-recursive.concrete-classes", SUM,
                m -> new ClassCountCalculator(m, ClassKinds.CONCRETE)).recursive();

    public static final MetricDefinition NUM_CYCLIC_DEPENDENCIES =
            define("package.cyclic-dependencies", NONE, m -> new PackageDependencyCalculator(m,
                            (map, aPackage) ->
                                // the component includes the package itself, which is not a cycle
                                map.calculateStronglyConnectedPackageComponents(aPackage).size() - 1))
                    .requiring(DependencyMap.INPUT);

    public static final MetricDefinition NUM_DEPENDENCY_PACKAGES =
            define("package.package-dependencies", NONE, m -> new PackageDependencyCalculator(m,
                            (map, aPackage) ->
                                map.calculatePackageToPackageDependencies(aPackage).size())).requiring(DependencyMap.INPUT);

    public static final MetricDefinition NUM_DEPENDENT_PACKAGES =
            define("package.dependent-packages", NONE, m -> new PackageDependencyCalculator(m,
                            (map, aPackage) ->
                                map.calculatePackageToPackageDependents(aPackage).size())).requiring(DependencyMap.INPUT);

    public static final MetricDefinition NUM_ENUM_CLASSES =
            define("package.enum-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.ENUM));

    public static final MetricDefinition NUM_ENUM_CLASSES_RECURSIVE =
            define("package-recursive.enum-classes", SUM,
                m -> new ClassCountCalculator(m, ClassKinds.ENUM)).recursive();

    public static final MetricDefinition NUM_INTERFACES =
            define("package.interfaces", SUM, m -> new ClassCountCalculator(m, ClassKinds.INTERFACE));

    public static final MetricDefinition NUM_INTERFACES_RECURSIVE =
            define("package-recursive.interfaces", SUM,
                m -> new ClassCountCalculator(m, ClassKinds.INTERFACE)).recursive();

    public static final MetricDefinition NUM_LAMBDAS =
            define("package.lambdas", SUM, NumLambdasPackageCalculator::new);

    public static final MetricDefinition NUM_LEAF_CLASSES =
            define("package.leaf-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.LEAF));

    public static final MetricDefinition NUM_LEAF_CLASSES_RECURSIVE =
            define("package-recursive.leaf-classes", SUM,
                m -> new ClassCountCalculator(m, ClassKinds.LEAF)).recursive();

    public static final MetricDefinition NUM_METHODS =
            define("package.methods", SUM, m -> new MethodCountCalculator(m, method -> true));

    public static final MetricDefinition NUM_METHODS_RECURSIVE =
            define("package-recursive.methods", SUM, m -> new MethodCountCalculator(m, method -> true)).recursive();

    public static final MetricDefinition NUM_PRODUCT_CLASSES =
            define("package.product-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.PRODUCT));

    public static final MetricDefinition NUM_PRODUCT_CLASSES_RECURSIVE =
            define("package-recursive.product-classes", SUM,
                m -> new ClassCountCalculator(m, ClassKinds.PRODUCT)).recursive();

    public static final MetricDefinition NUM_ROOT_CLASSES =
            define("package.root-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.ROOT));

    public static final MetricDefinition NUM_ROOT_CLASSES_RECURSIVE =
            define("package-recursive.root-classes", SUM,
                m -> new ClassCountCalculator(m, ClassKinds.ROOT)).recursive();

    public static final MetricDefinition NUM_TEST_ASSERTS =
            define("package.test-assertions", SUM, TestAssertCountCalculator::new);

    public static final MetricDefinition NUM_TEST_ASSERTS_RECURSIVE =
            define("package-recursive.test-assertions", SUM, TestAssertCountCalculator::new).recursive();

    public static final MetricDefinition NUM_TEST_CASES =
            define("package.test-cases", SUM, m -> new ClassCountCalculator(m, ClassKinds.TEST_CASE));

    public static final MetricDefinition NUM_TEST_CASES_RECURSIVE =
            define("package-recursive.test-cases", SUM,
                m -> new ClassCountCalculator(m, ClassKinds.TEST_CASE)).recursive();

    public static final MetricDefinition NUM_TEST_CLASSES =
            define("package.test-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.TEST));

    public static final MetricDefinition NUM_TEST_CLASSES_RECURSIVE =
            define("package-recursive.test-classes", SUM,
                m -> new ClassCountCalculator(m, ClassKinds.TEST)).recursive();

    public static final MetricDefinition NUM_TEST_METHODS =
            define("package.test-methods", SUM, m -> MethodCountCalculator.weighted(m, JUnitElements::testCount));

    public static final MetricDefinition NUM_TEST_METHODS_RECURSIVE =
            define("package-recursive.test-methods", SUM,
                m -> MethodCountCalculator.weighted(m, JUnitElements::testCount)).recursive();

    public static final MetricDefinition NUM_TOP_LEVEL_CLASSES =
            define("package.top-level-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.TOP_LEVEL_CLASS));

    public static final MetricDefinition NUM_TOP_LEVEL_CLASSES_RECURSIVE =
            define("package-recursive.top-level-classes", SUM,
                m -> new ClassCountCalculator(m, ClassKinds.TOP_LEVEL_CLASS)).recursive();

    public static final MetricDefinition NUM_TOP_LEVEL_INTERFACES =
            define("package.top-level-interfaces", SUM,
                m -> new ClassCountCalculator(m, ClassKinds.TOP_LEVEL_INTERFACE));

    public static final MetricDefinition NUM_TOP_LEVEL_INTERFACES_RECURSIVE =
            define("package-recursive.top-level-interfaces", SUM,
                m -> new ClassCountCalculator(m, ClassKinds.TOP_LEVEL_INTERFACE)).recursive();

    public static final MetricDefinition NUM_TRANSITIVE_DEPENDENCY_PACKAGES =
            define("package.transitive-package-dependencies", NONE, m -> new PackageDependencyCalculator(m,
                            (map, aPackage) ->
                                map.calculateTransitivePackageDependencies(aPackage))).requiring(DependencyMap.INPUT);

    public static final MetricDefinition NUM_TRANSITIVE_DEPENDENT_PACKAGES =
            define("package.transitive-dependent-packages", NONE, m -> new PackageDependencyCalculator(m,
                            (map, aPackage) ->
                                map.calculateTransitivePackageDependents(aPackage))).requiring(DependencyMap.INPUT);

    public static final MetricDefinition PERCENT_CLASSES_JAVADOCED =
            define("package.javadoc-class-coverage", RATIO, m -> new PercentJavadocedCalculator(m,
                            JavadocTarget.CLASSES, Rows.PER_COUNTED_ELEMENT));

    public static final MetricDefinition PERCENT_CLASSES_JAVADOCED_RECURSIVE =
            define("package-recursive.javadoc-class-coverage", RATIO, m -> new PercentJavadocedCalculator(m,
                            JavadocTarget.CLASSES, Rows.PER_COUNTED_ELEMENT)).recursive();

    public static final MetricDefinition PERCENT_FIELDS_JAVADOCED =
            define("package.javadoc-field-coverage", RATIO, m -> new PercentJavadocedCalculator(m,
                            JavadocTarget.FIELDS, Rows.PER_COUNTED_ELEMENT));

    public static final MetricDefinition PERCENT_FIELDS_JAVADOCED_RECURSIVE =
            define("package-recursive.javadoc-field-coverage", RATIO, m -> new PercentJavadocedCalculator(m,
                            JavadocTarget.FIELDS, Rows.PER_COUNTED_ELEMENT)).recursive();

    public static final MetricDefinition PERCENT_METHODS_JAVADOCED =
            define("package.javadoc-method-coverage", RATIO, m -> new PercentJavadocedCalculator(m,
                            JavadocTarget.METHODS, Rows.PER_COUNTED_ELEMENT));

    public static final MetricDefinition PERCENT_METHODS_JAVADOCED_RECURSIVE =
            define("package-recursive.javadoc-method-coverage", RATIO, m -> new PercentJavadocedCalculator(m,
                            JavadocTarget.METHODS, Rows.PER_COUNTED_ELEMENT)).recursive();

    public static final MetricDefinition SOURCE_LINES_OF_CODE =
            define("package.ncloc", SUM, m -> new FileMeasureCalculator(m, FileMeasure.SOURCE_LINES, file -> true));

    // isProduction/isTest, not isProductionCode/isTestCode: see LINES_OF_PRODUCT_CODE
    public static final MetricDefinition SOURCE_LINES_OF_CODE_PRODUCT =
            define("package.ncloc-product", SUM, m -> new FileMeasureCalculator(m, FileMeasure.SOURCE_LINES,
                            TestSources::isProduction));

    public static final MetricDefinition SOURCE_LINES_OF_CODE_PRODUCT_RECURSIVE =
            define("package-recursive.ncloc-product", SUM, m -> new FileMeasureCalculator(m, FileMeasure.SOURCE_LINES,
                            TestSources::isProduction)).recursive();

    public static final MetricDefinition SOURCE_LINES_OF_CODE_RECURSIVE =
            define("package-recursive.ncloc", SUM,
                m -> new FileMeasureCalculator(m, FileMeasure.SOURCE_LINES, file -> true)).recursive();

    public static final MetricDefinition SOURCE_LINES_OF_CODE_TEST =
            define("package.ncloc-test", SUM,
                m -> new FileMeasureCalculator(m, FileMeasure.SOURCE_LINES, TestSources::isTest));

    public static final MetricDefinition SOURCE_LINES_OF_CODE_TEST_RECURSIVE =
            define("package-recursive.ncloc-test", SUM, m -> new FileMeasureCalculator(m, FileMeasure.SOURCE_LINES,
                            TestSources::isTest)).recursive();

    public static final MetricDefinition TEST_RATIO =
            define("package.test-ratio", RATIO, TestRatioCalculator::new);

    public static final MetricDefinition TODO_COMMENT_COUNT =
            define("package.todo-comments", SUM,
                m -> new FileMeasureCalculator(m, FileMeasure.TODO_ITEMS, file -> true));

    public static final MetricDefinition TODO_COMMENT_COUNT_RECURSIVE =
            define("package-recursive.todo-comments", SUM,
                m -> new FileMeasureCalculator(m, FileMeasure.TODO_ITEMS, file -> true)).recursive();

    public static final MetricDefinition MAXIMUM_COGNITIVE_COMPLEXITY =
            define("package.cognitive-max", NONE, MaximumCognitiveComplexityCalculator::new);

    public static final MetricDefinition TOTAL_COGNITIVE_COMPLEXITY =
            define("package.cognitive-total", SUM, TotalCognitiveComplexityCalculator::new);

    public static final MetricDefinition TOTAL_CYCLOMATIC_COMPLEXITY =
            define("package.cc-total", SUM, TotalCyclomaticComplexityCalculator::new);

    public static final MetricDefinition TRUE_COMMENT_RATIO =
            define("package.true-comment-ratio", RATIO, TrueCommentRatioCalculator::new);

    public static final MetricDefinition TRUE_COMMENT_RATIO_RECURSIVE =
            define("package-recursive.true-comment-ratio", RATIO, TrueCommentRatioCalculator::new).recursive();

    public static final List<MetricDefinition> ALL = List.of(
            ABSTRACTNESS, ADJUSTED_LEVEL_ORDER, AFFERENT_COUPLING, AVERAGE_COGNITIVE_COMPLEXITY,
            AVERAGE_CYCLOMATIC_COMPLEXITY, COMMENT_LINES_OF_CODE, COMMENT_LINES_OF_CODE_RECURSIVE, COMMENT_RATIO, COMMENT_RATIO_RECURSIVE, DISTANCE,
            EFFERENT_COUPLING, ENCAPSULATION_RATIO, INSTABILITY, JAVADOC_LINES_OF_CODE,
            JAVADOC_LINES_OF_CODE_RECURSIVE, LEVEL_ORDER, LINES_OF_CODE, LINES_OF_CODE_RECURSIVE,
            LINES_OF_PRODUCT_CODE, LINES_OF_PRODUCT_CODE_RECURSIVE, LINES_OF_TEST_CODE, LINES_OF_TEST_CODE_RECURSIVE,
            MAXIMUM_COGNITIVE_COMPLEXITY, MUTABLE_FIELD_RATIO, NUM_ABSTRACT_CLASSES, NUM_ABSTRACT_CLASSES_RECURSIVE,
            NUM_ANNOTATION_CLASSES, NUM_ANNOTATION_CLASSES_RECURSIVE, NUM_ANONYMOUS_CLASSES, NUM_CLASSES,
            NUM_CLASSES_RECURSIVE,
            NUM_CONCRETE_CLASSES, NUM_CONCRETE_CLASSES_RECURSIVE, NUM_CYCLIC_DEPENDENCIES, NUM_DEPENDENCY_PACKAGES,
            NUM_DEPENDENT_PACKAGES, NUM_ENUM_CLASSES, NUM_ENUM_CLASSES_RECURSIVE, NUM_INTERFACES,
            NUM_INTERFACES_RECURSIVE, NUM_LAMBDAS, NUM_LEAF_CLASSES, NUM_LEAF_CLASSES_RECURSIVE, NUM_METHODS,
            NUM_METHODS_RECURSIVE, NUM_PRODUCT_CLASSES, NUM_PRODUCT_CLASSES_RECURSIVE, NUM_ROOT_CLASSES,
            NUM_ROOT_CLASSES_RECURSIVE, NUM_TEST_ASSERTS, NUM_TEST_ASSERTS_RECURSIVE, NUM_TEST_CASES,
            NUM_TEST_CASES_RECURSIVE, NUM_TEST_CLASSES, NUM_TEST_CLASSES_RECURSIVE, NUM_TEST_METHODS,
            NUM_TEST_METHODS_RECURSIVE, NUM_TOP_LEVEL_CLASSES, NUM_TOP_LEVEL_CLASSES_RECURSIVE,
            NUM_TOP_LEVEL_INTERFACES, NUM_TOP_LEVEL_INTERFACES_RECURSIVE, NUM_TRANSITIVE_DEPENDENCY_PACKAGES,
            NUM_TRANSITIVE_DEPENDENT_PACKAGES, PERCENT_CLASSES_JAVADOCED, PERCENT_CLASSES_JAVADOCED_RECURSIVE,
            PERCENT_FIELDS_JAVADOCED, PERCENT_FIELDS_JAVADOCED_RECURSIVE, PERCENT_METHODS_JAVADOCED,
            PERCENT_METHODS_JAVADOCED_RECURSIVE, SOURCE_LINES_OF_CODE, SOURCE_LINES_OF_CODE_PRODUCT,
            SOURCE_LINES_OF_CODE_PRODUCT_RECURSIVE, SOURCE_LINES_OF_CODE_RECURSIVE, SOURCE_LINES_OF_CODE_TEST,
            SOURCE_LINES_OF_CODE_TEST_RECURSIVE, TEST_RATIO, TODO_COMMENT_COUNT, TODO_COMMENT_COUNT_RECURSIVE,
            TOTAL_COGNITIVE_COMPLEXITY, TOTAL_CYCLOMATIC_COMPLEXITY, TRUE_COMMENT_RATIO,
            TRUE_COMMENT_RATIO_RECURSIVE);

    private static MetricDefinition define(String id, Aggregation aggregation,
            Function<? super Metric, ? extends MetricComputation> factory) {
        return MetricDefinition.define(id, MetricLevel.PACKAGE, aggregation, factory);
    }

    private PackageMetrics() {
    }
}
