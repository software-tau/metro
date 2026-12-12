package stau.metro.metrics.project;

import com.intellij.ide.highlighter.JavaFileType;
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
import stau.metro.metrics.dependency.DependencyMap;
import stau.metro.metrics.psi.FileTypes;
import stau.metro.metrics.psi.JUnitElements;
import stau.metro.metrics.psi.TestSources;

import java.util.List;
import java.util.function.Function;

import static stau.metro.core.Aggregation.AVERAGE;
import static stau.metro.core.Aggregation.NONE;
import static stau.metro.core.Aggregation.RATIO;
import static stau.metro.core.Aggregation.SUM;

/**
 * The project metrics, in the order they are registered. One constant per metric.
 */
public final class ProjectMetrics {

    public static final MetricDefinition COMMENT_LINES_OF_CODE =
            define("project.cloc", SUM, CommentLinesCalculator::new);

    public static final MetricDefinition COMMENT_RATIO =
            define("project.comment-ratio", RATIO, CommentRatioCalculator::new);

    public static final MetricDefinition LINES_OF_CODE =
            define("project.loc", SUM, m -> new FileMeasureCalculator(m, FileMeasure.LINES, file -> true));

    public static final MetricDefinition LINES_OF_HTML =
            define("project.html-lines", SUM, m -> new FileMeasureCalculator(m, FileMeasure.LINES,
                            FileMeasureCalculator.ofType(FileTypes.byName("HTML"))));

    public static final MetricDefinition LINES_OF_PRODUCT_CODE =
            define("project.loc-product", SUM,
                m -> new FileMeasureCalculator(m, FileMeasure.LINES, TestSources::isProductionCode));

    public static final MetricDefinition LINES_OF_TEST_CODE =
            define("project.loc-test", SUM,
                m -> new FileMeasureCalculator(m, FileMeasure.LINES, TestSources::isTestCode));

    public static final MetricDefinition LINES_OF_XML =
            define("project.xml-lines", SUM, m -> new FileMeasureCalculator(m, FileMeasure.LINES,
                            FileMeasureCalculator.ofType(FileTypes.byName("XML"))));

    public static final MetricDefinition NUM_FILES =
            define("project.files", SUM, m -> new FileMeasureCalculator(m, FileMeasure.FILES, file -> true));

    public static final MetricDefinition NUM_HTML_FILES =
            define("project.html-files", SUM, m -> new FileMeasureCalculator(m, FileMeasure.FILES,
                            FileMeasureCalculator.ofType(FileTypes.byName("HTML"))));

    public static final MetricDefinition NUM_MODULES_IN_PROJECT =
            define("project.modules", SUM, NumModulesInProjectCalculator::new);

    public static final MetricDefinition NUM_XML_FILES =
            define("project.xml-files", SUM, m -> new FileMeasureCalculator(m, FileMeasure.FILES,
                            FileMeasureCalculator.ofType(FileTypes.byName("XML"))));

    public static final MetricDefinition SOURCE_LINES_OF_CODE_PRODUCT =
            define("project.ncloc-product", SUM, m -> new FileMeasureCalculator(m, FileMeasure.SOURCE_LINES,
                            TestSources::isProductionCode));

    public static final MetricDefinition SOURCE_LINES_OF_CODE =
            define("project.ncloc", SUM, m -> new FileMeasureCalculator(m, FileMeasure.SOURCE_LINES, file -> true));

    public static final MetricDefinition SOURCE_LINES_OF_CODE_TEST =
            define("project.ncloc-test", SUM, m -> new FileMeasureCalculator(m, FileMeasure.SOURCE_LINES,
                            TestSources::isTestCode));

    public static final MetricDefinition TEST_RATIO =
            define("project.test-ratio", RATIO, TestRatioCalculator::new);

    public static final MetricDefinition TODO_COMMENT_COUNT =
            define("project.todo-comments", SUM,
                m -> new FileMeasureCalculator(m, FileMeasure.TODO_ITEMS, file -> true));

    public static final MetricDefinition TRUE_COMMENT_RATIO =
            define("project.true-comment-ratio", RATIO, TrueCommentRatioCalculator::new);

    public static final MetricDefinition ATTRIBUTE_HIDING_FACTOR =
            define("project.ahf", RATIO, AttributeHidingFactorProjectCalculator::new);

    public static final MetricDefinition ATTRIBUTE_INHERITANCE_FACTOR =
            define("project.aif", RATIO, AttributeInheritanceFactorProjectCalculator::new);

    public static final MetricDefinition AVERAGE_COGNITIVE_COMPLEXITY =
            define("project.cognitive-avg", AVERAGE, AverageCognitiveComplexityCalculator::new);

    public static final MetricDefinition AVERAGE_CYCLOMATIC_COMPLEXITY =
            define("project.cc-avg", AVERAGE, AverageCyclomaticComplexityCalculator::new);

    public static final MetricDefinition COUPLING_FACTOR =
            define("project.cf", RATIO, CouplingFactorProjectCalculator::new).requiring(DependencyMap.INPUT);

    public static final MetricDefinition JAVADOC_LINES_OF_CODE =
            define("project.jloc", SUM, JavadocLinesCalculator::new);

    public static final MetricDefinition LINES_OF_JAVA =
            define("project.java-lines", SUM, m -> new FileMeasureCalculator(m, FileMeasure.LINES,
                            FileMeasureCalculator.ofType(JavaFileType.INSTANCE)));

    public static final MetricDefinition METHOD_HIDING_FACTOR =
            define("project.mhf", RATIO, MethodHidingFactorProjectCalculator::new);

    public static final MetricDefinition METHOD_INHERITANCE_FACTOR =
            define("project.mif", RATIO, MethodInheritanceFactorProjectCalculator::new);

    public static final MetricDefinition MUTABLE_FIELD_RATIO =
            define("project.mutable-field-ratio", RATIO, MutableFieldRatioCalculator::new);

    public static final MetricDefinition NUM_ABSTRACT_CLASSES =
            define("project.abstract-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.ABSTRACT));

    public static final MetricDefinition NUM_ANNOTATION_CLASSES =
            define("project.annotation-interfaces", SUM, m -> new ClassCountCalculator(m, ClassKinds.ANNOTATION));

    public static final MetricDefinition NUM_CLASSES =
            define("project.classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.ALL));

    public static final MetricDefinition NUM_CONCRETE_CLASSES =
            define("project.concrete-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.CONCRETE));

    public static final MetricDefinition NUM_ENUM_CLASSES =
            define("project.enum-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.ENUM));

    public static final MetricDefinition NUM_INTERFACES =
            define("project.interfaces", SUM, m -> new ClassCountCalculator(m, ClassKinds.INTERFACE));

    public static final MetricDefinition NUM_JAVA_FILES =
            define("project.java-files", SUM, m -> new FileMeasureCalculator(m, FileMeasure.FILES,
                            FileMeasureCalculator.ofType(JavaFileType.INSTANCE)));

    public static final MetricDefinition NUM_LEAF_CLASSES =
            define("project.leaf-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.LEAF));

    public static final MetricDefinition NUM_METHODS =
            define("project.methods", SUM, m -> new MethodCountCalculator(m, method -> true));

    public static final MetricDefinition NUM_PACKAGES =
            define("project.packages", SUM, NumPackagesCalculator::new);

    public static final MetricDefinition NUM_PRODUCT_CLASSES =
            define("project.product-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.PRODUCT));

    public static final MetricDefinition NUM_ROOT_CLASSES =
            define("project.root-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.ROOT));

    public static final MetricDefinition NUM_TEST_ASSERTS =
            define("project.test-assertions", SUM, TestAssertCountCalculator::new);

    public static final MetricDefinition NUM_TEST_CASES =
            define("project.test-cases", SUM, m -> new ClassCountCalculator(m, ClassKinds.TEST_CASE));

    public static final MetricDefinition NUM_TEST_CLASSES =
            define("project.test-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.TEST));

    public static final MetricDefinition NUM_TEST_METHODS =
            define("project.test-methods", SUM, m -> MethodCountCalculator.weighted(m, JUnitElements::testCount));

    public static final MetricDefinition NUM_TOP_LEVEL_CLASSES =
            define("project.top-level-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.TOP_LEVEL_CLASS));

    public static final MetricDefinition NUM_TOP_LEVEL_INTERFACES =
            define("project.top-level-interfaces", SUM,
                m -> new ClassCountCalculator(m, ClassKinds.TOP_LEVEL_INTERFACE));

    public static final MetricDefinition PERCENT_CLASSES_JAVADOCED =
            define("project.javadoc-class-coverage", RATIO, m -> new PercentJavadocedCalculator(m,
                            JavadocTarget.CLASSES, Rows.PER_COUNTED_ELEMENT));

    public static final MetricDefinition PERCENT_FIELDS_JAVADOCED =
            define("project.javadoc-field-coverage", RATIO, m -> new PercentJavadocedCalculator(m,
                            JavadocTarget.FIELDS, Rows.PER_COUNTED_ELEMENT));

    public static final MetricDefinition PERCENT_METHODS_JAVADOCED =
            define("project.javadoc-method-coverage", RATIO, m -> new PercentJavadocedCalculator(m,
                            JavadocTarget.METHODS, Rows.PER_COUNTED_ELEMENT));

    public static final MetricDefinition POLYMORPHISM_FACTOR =
            define("project.pf", RATIO, PolymorphismFactorProjectCalculator::new);

    public static final MetricDefinition MAXIMUM_COGNITIVE_COMPLEXITY =
            define("project.cognitive-max", NONE, MaximumCognitiveComplexityCalculator::new);

    public static final MetricDefinition TOTAL_COGNITIVE_COMPLEXITY =
            define("project.cognitive-total", SUM, TotalCognitiveComplexityCalculator::new);

    public static final MetricDefinition TOTAL_CYCLOMATIC_COMPLEXITY =
            define("project.cc-total", SUM, TotalCyclomaticComplexityCalculator::new);

    public static final List<MetricDefinition> GENERAL = List.of(
            COMMENT_LINES_OF_CODE, COMMENT_RATIO, LINES_OF_CODE, LINES_OF_HTML, LINES_OF_PRODUCT_CODE,
            LINES_OF_TEST_CODE, LINES_OF_XML, NUM_FILES, NUM_HTML_FILES, NUM_MODULES_IN_PROJECT, NUM_XML_FILES,
            SOURCE_LINES_OF_CODE_PRODUCT, SOURCE_LINES_OF_CODE, SOURCE_LINES_OF_CODE_TEST, TEST_RATIO,
            TODO_COMMENT_COUNT, TRUE_COMMENT_RATIO);

    public static final List<MetricDefinition> JAVA = List.of(
            ATTRIBUTE_HIDING_FACTOR, ATTRIBUTE_INHERITANCE_FACTOR, AVERAGE_COGNITIVE_COMPLEXITY,
            AVERAGE_CYCLOMATIC_COMPLEXITY, COUPLING_FACTOR, JAVADOC_LINES_OF_CODE, LINES_OF_JAVA,
            MAXIMUM_COGNITIVE_COMPLEXITY, METHOD_HIDING_FACTOR, METHOD_INHERITANCE_FACTOR, MUTABLE_FIELD_RATIO,
            NUM_ABSTRACT_CLASSES, NUM_ANNOTATION_CLASSES, NUM_CLASSES, NUM_CONCRETE_CLASSES, NUM_ENUM_CLASSES,
            NUM_INTERFACES, NUM_JAVA_FILES, NUM_LEAF_CLASSES, NUM_METHODS, NUM_PACKAGES, NUM_PRODUCT_CLASSES,
            NUM_ROOT_CLASSES, NUM_TEST_ASSERTS, NUM_TEST_CASES, NUM_TEST_CLASSES, NUM_TEST_METHODS,
            NUM_TOP_LEVEL_CLASSES, NUM_TOP_LEVEL_INTERFACES, PERCENT_CLASSES_JAVADOCED, PERCENT_FIELDS_JAVADOCED,
            PERCENT_METHODS_JAVADOCED, POLYMORPHISM_FACTOR, TOTAL_COGNITIVE_COMPLEXITY, TOTAL_CYCLOMATIC_COMPLEXITY);

    private static MetricDefinition define(String id, Aggregation aggregation,
            Function<? super Metric, ? extends MetricComputation> factory) {
        return MetricDefinition.define(id, MetricLevel.PROJECT, aggregation, factory);
    }

    private ProjectMetrics() {
    }
}
