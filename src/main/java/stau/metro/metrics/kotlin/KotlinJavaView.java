package stau.metro.metrics.kotlin;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.LanguageMeasure;
import stau.metro.core.Metric;
import stau.metro.core.MetricDefinition;
import stau.metro.core.RowContribution;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.dependency.DependencyMap;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/// The metrics whose Kotlin values are computed on the classes that Java sees for Kotlin, the light classes: the
/// dependency graph, the inheritors, the methods that Java sees and their callers, and the tests. Only a source file
/// of the JVM has them ([KotlinFiles#hasJavaView]); a script or a file of another platform, measured when the settings
/// ask for it, has none, and these metrics leave it out: its rows have no value and it adds nothing to the packages,
/// the modules and the project. Their help says so ([KotlinLanguageSupport#helpNote]).
///
/// The rest of the metrics are computed from the Kotlin tree and what it resolves to, and give such a file the values
/// they give a file of the JVM.
final class KotlinJavaView {

    /// The method, class and interface metrics whose Kotlin computation asks the light classes: the calls of a
    /// method, its overriding, the hierarchy, the operations (counted as Java sees them), the inherited attributes
    /// and the sizes that add them, the access to foreign data and the foreign operations (whose classes are the
    /// nodes of the graph) and the tests (recognised by the methods and the supertypes that Java sees). The metrics
    /// of the dependency map are found by their input ([#needs]).
    private static final Set<String> MEASURES = ids(
            MethodMetrics.NUM_TIMES_CALLED, MethodMetrics.NUM_TIMES_CALLED_PRODUCT, MethodMetrics.NUM_TIMES_CALLED_TEST,
            MethodMetrics.NUM_OVERRIDES, MethodMetrics.NUM_IMPLEMENTATIONS, MethodMetrics.ACCESS_TO_FOREIGN_DATA,
            MethodMetrics.FOREIGN_DATA_PROVIDERS, MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES,
            MethodMetrics.COUPLING_INTENSITY, MethodMetrics.COUPLING_DISPERSION,
            ClassMetrics.DEPTH_OF_INHERITANCE, ClassMetrics.NUM_CHILDREN, ClassMetrics.NUM_SUBCLASSES,
            ClassMetrics.NUM_INTERFACES_IMPLEMENTED, InterfaceMetrics.NUM_IMPLEMENTATIONS,
            InterfaceMetrics.NUM_SUBINTERFACES,
            ClassMetrics.CLASS_SIZE_OPERATIONS, ClassMetrics.NUM_OPERATIONS_ADDED,
            ClassMetrics.NUM_OPERATIONS_INHERITED, ClassMetrics.NUM_OPERATIONS_OVERRIDDEN,
            InterfaceMetrics.INTERFACE_SIZE_OPERATIONS,
            ClassMetrics.NUM_ATTRIBUTES_INHERITED, ClassMetrics.CLASS_SIZE_ATTRIBUTES,
            ClassMetrics.CLASS_SIZE_OPERATIONS_ATTRIBUTES, InterfaceMetrics.INTERFACE_SIZE_OPERATIONS_ATTRIBUTES,
            ClassMetrics.ACCESS_TO_FOREIGN_DATA, ClassMetrics.NUM_TEST_METHODS, ClassMetrics.NUM_TEST_ASSERTS);

    /// The package, module and project metrics whose Kotlin contribution asks the light classes: the root and leaf
    /// classes (by the inheritors), the encapsulation (by the uses of the nodes) and the tests.
    private static final Set<String> CONTRIBUTIONS = ids(
            PackageMetrics.NUM_ROOT_CLASSES, PackageMetrics.NUM_ROOT_CLASSES_RECURSIVE, ModuleMetrics.NUM_ROOT_CLASSES,
            ProjectMetrics.NUM_ROOT_CLASSES,
            PackageMetrics.NUM_LEAF_CLASSES, PackageMetrics.NUM_LEAF_CLASSES_RECURSIVE, ModuleMetrics.NUM_LEAF_CLASSES,
            ProjectMetrics.NUM_LEAF_CLASSES,
            PackageMetrics.ENCAPSULATION_RATIO, ModuleMetrics.ENCAPSULATION_RATIO,
            PackageMetrics.NUM_TEST_CASES, PackageMetrics.NUM_TEST_CASES_RECURSIVE, ModuleMetrics.NUM_TEST_CASES,
            ProjectMetrics.NUM_TEST_CASES,
            PackageMetrics.NUM_TEST_METHODS, PackageMetrics.NUM_TEST_METHODS_RECURSIVE, ModuleMetrics.NUM_TEST_METHODS,
            ProjectMetrics.NUM_TEST_METHODS,
            PackageMetrics.NUM_TEST_ASSERTS, PackageMetrics.NUM_TEST_ASSERTS_RECURSIVE, ModuleMetrics.NUM_TEST_ASSERTS,
            ProjectMetrics.NUM_TEST_ASSERTS);

    /// The package and project metrics that only Java computes, which see Kotlin through the classes of the graph
    /// (`LanguageSupport.graphClasses`; the polymorphism factor, through `unnamedClasses` too) and do not declare the
    /// dependency map: the abstractness of a package and the MOOD factors.
    private static final Set<String> JAVA = ids(PackageMetrics.ABSTRACTNESS,
            ProjectMetrics.METHOD_HIDING_FACTOR, ProjectMetrics.ATTRIBUTE_HIDING_FACTOR,
            ProjectMetrics.METHOD_INHERITANCE_FACTOR, ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR,
            ProjectMetrics.POLYMORPHISM_FACTOR);

    private KotlinJavaView() {
    }

    /// Whether the Kotlin values of the metric need the light classes: it is one of the lists of this class, or it
    /// reads the dependency map, whose classes are those that Java sees.
    static boolean needs(@NotNull Metric metric) {
        final String id = metric.getId();
        return MEASURES.contains(id) || CONTRIBUTIONS.contains(id) || JAVA.contains(id)
                || metric.getInputs().contains(DependencyMap.INPUT);
    }

    /// The measure, for the files with the Java view only: a script or a file of another platform gets nothing.
    static @NotNull LanguageMeasure measureWithJavaView(@NotNull LanguageMeasure measure) {
        return (file, context, out) -> {
            if (KotlinFiles.hasJavaView(file)) {
                measure.measure(file, context, out);
            }
        };
    }

    /// The contribution, for the files with the Java view only: a script or a file of another platform adds no row.
    static @NotNull RowContribution contributionWithJavaView(@NotNull RowContribution contribution) {
        return (file, context, tally) -> {
            if (KotlinFiles.hasJavaView(file)) {
                contribution.contribute(file, context, tally);
            }
        };
    }

    private static Set<String> ids(MetricDefinition... metrics) {
        return Stream.of(metrics).map(MetricDefinition::getId).collect(Collectors.toUnmodifiableSet());
    }
}
