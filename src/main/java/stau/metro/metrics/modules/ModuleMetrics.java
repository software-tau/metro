package stau.metro.metrics.modules;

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
import stau.metro.metrics.psi.FileTypes;
import stau.metro.metrics.psi.TestSources;

import java.util.List;
import java.util.function.Function;

import static stau.metro.core.Aggregation.AVERAGE;
import static stau.metro.core.Aggregation.NONE;
import static stau.metro.core.Aggregation.RATIO;
import static stau.metro.core.Aggregation.SUM;

/**
 * The module metrics, in the order they are registered. One constant per metric.
 */
public final class ModuleMetrics {

    public static final MetricDefinition COMMENT_LINES_OF_CODE =
            define("module.cloc", SUM, CommentLinesCalculator::new);

    public static final MetricDefinition COMMENT_RATIO =
            define("module.comment-ratio", RATIO, CommentRatioCalculator::new);

    public static final MetricDefinition LINES_OF_CODE =
            define("module.loc", SUM, m -> new FileMeasureCalculator(m, FileMeasure.LINES, file -> true));

    public static final MetricDefinition LINES_OF_HTML =
            define("module.html-lines", SUM, m -> new FileMeasureCalculator(m, FileMeasure.LINES,
                            FileMeasureCalculator.ofType(FileTypes.byName("HTML"))));

    public static final MetricDefinition LINES_OF_PRODUCT_CODE =
            define("module.loc-product", SUM,
                m -> new FileMeasureCalculator(m, FileMeasure.LINES, TestSources::isProductionCode));

    public static final MetricDefinition LINES_OF_TEST_CODE =
            define("module.loc-test", SUM,
                m -> new FileMeasureCalculator(m, FileMeasure.LINES, TestSources::isTestCode));

    public static final MetricDefinition LINES_OF_XML =
            define("module.xml-lines", SUM, m -> new FileMeasureCalculator(m, FileMeasure.LINES,
                            FileMeasureCalculator.ofType(FileTypes.byName("XML"))));

    public static final MetricDefinition NUM_FILES =
            define("module.files", SUM, m -> new FileMeasureCalculator(m, FileMeasure.FILES, file -> true));

    public static final MetricDefinition NUM_HTML_FILES =
            define("module.html-files", SUM, m -> new FileMeasureCalculator(m, FileMeasure.FILES,
                            FileMeasureCalculator.ofType(FileTypes.byName("HTML"))));

    public static final MetricDefinition NUM_XML_FILES =
            define("module.xml-files", SUM, m -> new FileMeasureCalculator(m, FileMeasure.FILES,
                            FileMeasureCalculator.ofType(FileTypes.byName("XML"))));

    public static final MetricDefinition SOURCE_LINES_OF_CODE =
            define("module.ncloc", SUM, m -> new FileMeasureCalculator(m, FileMeasure.SOURCE_LINES, file -> true));

    public static final MetricDefinition SOURCE_LINES_OF_CODE_PRODUCT =
            define("module.ncloc-product", SUM, m -> new FileMeasureCalculator(m, FileMeasure.SOURCE_LINES,
                            TestSources::isProductionCode));

    public static final MetricDefinition SOURCE_LINES_OF_CODE_TEST =
            define("module.ncloc-test", SUM,
                m -> new FileMeasureCalculator(m, FileMeasure.SOURCE_LINES, TestSources::isTestCode));

    public static final MetricDefinition TEST_RATIO =
            define("module.test-ratio", RATIO, TestRatioCalculator::new);

    public static final MetricDefinition TODO_COMMENT_COUNT =
            define("module.todo-comments", SUM,
                m -> new FileMeasureCalculator(m, FileMeasure.TODO_ITEMS, file -> true));

    public static final MetricDefinition TRUE_COMMENT_RATIO =
            define("module.true-comment-ratio", RATIO, TrueCommentRatioCalculator::new);

    public static final MetricDefinition AVERAGE_COGNITIVE_COMPLEXITY =
            define("module.cognitive-avg", AVERAGE, AverageCognitiveComplexityCalculator::new);

    public static final MetricDefinition AVERAGE_CYCLOMATIC_COMPLEXITY =
            define("module.cc-avg", AVERAGE, AverageCyclomaticComplexityCalculator::new);

    public static final MetricDefinition ENCAPSULATION_RATIO =
            define("module.encapsulation-ratio", RATIO,
                    m -> new EncapsulationRatioCalculator(m, ClassReferenceCache::isUsedOutsideItsModule));

    public static final MetricDefinition JAVADOC_LINES_OF_CODE =
            define("module.jloc", SUM, JavadocLinesCalculator::new);

    public static final MetricDefinition LINES_OF_JAVA =
            define("module.java-lines", SUM, m -> new FileMeasureCalculator(m, FileMeasure.LINES,
                            FileMeasureCalculator.ofType(JavaFileType.INSTANCE)));

    public static final MetricDefinition MUTABLE_FIELD_RATIO =
            define("module.mutable-field-ratio", RATIO, MutableFieldRatioCalculator::new);

    public static final MetricDefinition NUM_ABSTRACT_CLASSES =
            define("module.abstract-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.ABSTRACT));

    public static final MetricDefinition NUM_ANNOTATION_CLASSES =
            define("module.annotation-interfaces", SUM, m -> new ClassCountCalculator(m, ClassKinds.ANNOTATION));

    public static final MetricDefinition NUM_CLASSES =
            define("module.classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.ALL));

    public static final MetricDefinition NUM_CONCRETE_CLASSES =
            define("module.concrete-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.CONCRETE));

    public static final MetricDefinition NUM_ENUM_CLASSES =
            define("module.enum-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.ENUM));

    public static final MetricDefinition NUM_INTERFACES =
            define("module.interfaces", SUM, m -> new ClassCountCalculator(m, ClassKinds.INTERFACE));

    public static final MetricDefinition NUM_JAVA_FILES =
            define("module.java-files", SUM, m -> new FileMeasureCalculator(m, FileMeasure.FILES,
                            FileMeasureCalculator.ofType(JavaFileType.INSTANCE)));

    public static final MetricDefinition NUM_LEAF_CLASSES =
            define("module.leaf-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.LEAF));

    public static final MetricDefinition NUM_METHODS =
            define("module.methods", SUM, m -> new MethodCountCalculator(m, method -> true));

    public static final MetricDefinition NUM_PRODUCT_CLASSES =
            define("module.product-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.PRODUCT));

    public static final MetricDefinition NUM_ROOT_CLASSES =
            define("module.root-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.ROOT));

    public static final MetricDefinition NUM_TEST_ASSERTS =
            define("module.test-assertions", SUM, TestAssertCountCalculator::new);

    public static final MetricDefinition NUM_TEST_CASES =
            define("module.test-cases", SUM, m -> new ClassCountCalculator(m, ClassKinds.TEST_CASE));

    public static final MetricDefinition NUM_TEST_CLASSES =
            define("module.test-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.TEST));

    public static final MetricDefinition NUM_TEST_METHODS =
            define("module.test-methods", SUM, NumTestMethodsModuleCalculator::new);

    public static final MetricDefinition NUM_TOP_LEVEL_CLASSES =
            define("module.top-level-classes", SUM, m -> new ClassCountCalculator(m, ClassKinds.TOP_LEVEL_CLASS));

    public static final MetricDefinition NUM_TOP_LEVEL_INTERFACES =
            define("module.top-level-interfaces", SUM,
                m -> new ClassCountCalculator(m, ClassKinds.TOP_LEVEL_INTERFACE));

    public static final MetricDefinition PERCENT_CLASSES_JAVADOCED =
            define("module.javadoc-class-coverage", RATIO, m -> new PercentJavadocedCalculator(m,
                            JavadocTarget.CLASSES, Rows.PER_JAVA_FILE));

    public static final MetricDefinition PERCENT_FIELDS_JAVADOCED =
            define("module.javadoc-field-coverage", RATIO, m -> new PercentJavadocedCalculator(m,
                            JavadocTarget.FIELDS, Rows.PER_JAVA_FILE));

    public static final MetricDefinition PERCENT_METHODS_JAVADOCED =
            define("module.javadoc-method-coverage", RATIO, m -> new PercentJavadocedCalculator(m,
                            JavadocTarget.METHODS, Rows.PER_JAVA_FILE));

    public static final MetricDefinition MAXIMUM_COGNITIVE_COMPLEXITY =
            define("module.cognitive-max", NONE, MaximumCognitiveComplexityCalculator::new);

    public static final MetricDefinition TOTAL_COGNITIVE_COMPLEXITY =
            define("module.cognitive-total", SUM, TotalCognitiveComplexityCalculator::new);

    public static final MetricDefinition TOTAL_CYCLOMATIC_COMPLEXITY =
            define("module.cc-total", SUM, TotalCyclomaticComplexityCalculator::new);

    public static final MetricDefinition EXPORTED_PACKAGES =
            define("module.exported-packages", SUM,
                m -> new ModuleDescriptorCalculator(m, ModuleDescriptorCalculator.EXPORTED_PACKAGES, false));

    public static final MetricDefinition EXPORTED_PACKAGES_RATIO =
            define("module.exported-packages-ratio", RATIO,
                m -> new ModuleDescriptorCalculator(m, ModuleDescriptorCalculator.EXPORTED_PACKAGES, true));

    public static final MetricDefinition OPEN_MODULE =
            define("module.open", SUM,
                m -> new ModuleDescriptorCalculator(m, ModuleDescriptorCalculator.OPEN_MODULE, false));

    public static final MetricDefinition OPENED_PACKAGES =
            define("module.opened-packages", SUM,
                m -> new ModuleDescriptorCalculator(m, ModuleDescriptorCalculator.OPENED_PACKAGES, false));

    public static final MetricDefinition REQUIRES =
            define("module.requires", SUM,
                m -> new ModuleDescriptorCalculator(m, ModuleDescriptorCalculator.REQUIRES, false));

    public static final MetricDefinition REQUIRES_TRANSITIVE =
            define("module.requires-transitive", SUM,
                m -> new ModuleDescriptorCalculator(m, ModuleDescriptorCalculator.REQUIRES_TRANSITIVE, false));

    public static final MetricDefinition SERVICES_PROVIDED =
            define("module.services-provided", SUM,
                m -> new ModuleDescriptorCalculator(m, ModuleDescriptorCalculator.PROVIDES, false));

    public static final MetricDefinition SERVICES_USED =
            define("module.services-used", SUM,
                m -> new ModuleDescriptorCalculator(m, ModuleDescriptorCalculator.USES, false));

    public static final List<MetricDefinition> GENERAL = List.of(
            COMMENT_LINES_OF_CODE, COMMENT_RATIO, LINES_OF_CODE, LINES_OF_HTML, LINES_OF_PRODUCT_CODE,
            LINES_OF_TEST_CODE, LINES_OF_XML, NUM_FILES, NUM_HTML_FILES, NUM_XML_FILES, SOURCE_LINES_OF_CODE,
            SOURCE_LINES_OF_CODE_PRODUCT, SOURCE_LINES_OF_CODE_TEST, TEST_RATIO, TODO_COMMENT_COUNT,
            TRUE_COMMENT_RATIO);

    public static final List<MetricDefinition> JAVA = List.of(
            AVERAGE_COGNITIVE_COMPLEXITY, AVERAGE_CYCLOMATIC_COMPLEXITY, ENCAPSULATION_RATIO, EXPORTED_PACKAGES,
            EXPORTED_PACKAGES_RATIO, JAVADOC_LINES_OF_CODE, LINES_OF_JAVA, MAXIMUM_COGNITIVE_COMPLEXITY,
            MUTABLE_FIELD_RATIO, NUM_ABSTRACT_CLASSES, NUM_ANNOTATION_CLASSES, NUM_CLASSES, NUM_CONCRETE_CLASSES, NUM_ENUM_CLASSES,
            NUM_INTERFACES, NUM_JAVA_FILES, NUM_LEAF_CLASSES, NUM_METHODS, NUM_PRODUCT_CLASSES, NUM_ROOT_CLASSES,
            NUM_TEST_ASSERTS, NUM_TEST_CASES, NUM_TEST_CLASSES, NUM_TEST_METHODS, NUM_TOP_LEVEL_CLASSES,
            NUM_TOP_LEVEL_INTERFACES, OPEN_MODULE, OPENED_PACKAGES, PERCENT_CLASSES_JAVADOCED,
            PERCENT_FIELDS_JAVADOCED, PERCENT_METHODS_JAVADOCED, REQUIRES, REQUIRES_TRANSITIVE, SERVICES_PROVIDED,
            SERVICES_USED, TOTAL_COGNITIVE_COMPLEXITY, TOTAL_CYCLOMATIC_COMPLEXITY);

    private static MetricDefinition define(String id, Aggregation aggregation,
            Function<? super Metric, ? extends MetricComputation> factory) {
        return MetricDefinition.define(id, MetricLevel.MODULE, aggregation, factory);
    }

    private ModuleMetrics() {
    }
}
