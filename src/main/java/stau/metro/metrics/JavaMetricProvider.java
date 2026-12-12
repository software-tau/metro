package stau.metro.metrics;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.MetricProvider;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.profile.QuickHealthCheckProfile;

import java.util.ArrayList;
import java.util.List;

public class JavaMetricProvider implements MetricProvider {

    private static PrebuiltMetricProfile createChidamberKemererProfile() {
        return PrebuiltMetricProfile.of("chidamber-kemerer",
                ClassMetrics.COUPLING_BETWEEN_OBJECTS, ClassMetrics.DEPTH_OF_INHERITANCE,
                ClassMetrics.LACK_OF_COHESION_OF_METHODS, ClassMetrics.NUM_CHILDREN, ClassMetrics.RESPONSE_FOR_CLASS,
                ClassMetrics.WEIGHTED_METHOD_COMPLEXITY);
    }

    private static PrebuiltMetricProfile createClassCountProfile() {
        return PrebuiltMetricProfile.of("class-count",
                ProjectMetrics.NUM_CLASSES, ModuleMetrics.NUM_CLASSES, PackageMetrics.NUM_CLASSES,
                PackageMetrics.NUM_CLASSES_RECURSIVE, ProjectMetrics.NUM_PRODUCT_CLASSES,
                ModuleMetrics.NUM_PRODUCT_CLASSES, PackageMetrics.NUM_PRODUCT_CLASSES,
                PackageMetrics.NUM_PRODUCT_CLASSES_RECURSIVE, ProjectMetrics.NUM_TEST_CLASSES,
                ModuleMetrics.NUM_TEST_CLASSES, PackageMetrics.NUM_TEST_CLASSES,
                PackageMetrics.NUM_TEST_CLASSES_RECURSIVE);
    }

    private static PrebuiltMetricProfile createCodeSizeProfile() {
        return PrebuiltMetricProfile.of("lines-of-code",
                ClassMetrics.COMMENT_LINES_OF_CODE, InterfaceMetrics.COMMENT_LINES_OF_CODE,
                MethodMetrics.COMMENT_LINES_OF_CODE, PackageMetrics.COMMENT_LINES_OF_CODE,
                PackageMetrics.COMMENT_LINES_OF_CODE_RECURSIVE, ClassMetrics.JAVADOC_LINES_OF_CODE,
                InterfaceMetrics.JAVADOC_LINES_OF_CODE, MethodMetrics.JAVADOC_LINES_OF_CODE,
                ModuleMetrics.JAVADOC_LINES_OF_CODE, PackageMetrics.JAVADOC_LINES_OF_CODE,
                ProjectMetrics.JAVADOC_LINES_OF_CODE, PackageMetrics.JAVADOC_LINES_OF_CODE_RECURSIVE,
                ClassMetrics.LINES_OF_CODE, InterfaceMetrics.LINES_OF_CODE, MethodMetrics.LINES_OF_CODE,
                PackageMetrics.LINES_OF_CODE, PackageMetrics.LINES_OF_CODE_RECURSIVE, ModuleMetrics.LINES_OF_JAVA,
                ProjectMetrics.LINES_OF_JAVA, PackageMetrics.LINES_OF_PRODUCT_CODE,
                PackageMetrics.LINES_OF_PRODUCT_CODE_RECURSIVE, PackageMetrics.LINES_OF_TEST_CODE,
                PackageMetrics.LINES_OF_TEST_CODE_RECURSIVE, MethodMetrics.RELATIVE_LINES_OF_CODE,
                ClassMetrics.SOURCE_LINES_OF_CODE, InterfaceMetrics.SOURCE_LINES_OF_CODE,
                MethodMetrics.SOURCE_LINES_OF_CODE, PackageMetrics.SOURCE_LINES_OF_CODE,
                PackageMetrics.SOURCE_LINES_OF_CODE_PRODUCT, PackageMetrics.SOURCE_LINES_OF_CODE_PRODUCT_RECURSIVE,
                PackageMetrics.SOURCE_LINES_OF_CODE_RECURSIVE, PackageMetrics.SOURCE_LINES_OF_CODE_TEST,
                PackageMetrics.SOURCE_LINES_OF_CODE_TEST_RECURSIVE);
    }

    private static PrebuiltMetricProfile createComplexityProfile() {
        return PrebuiltMetricProfile.of("complexity",
                ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY, ModuleMetrics.AVERAGE_COGNITIVE_COMPLEXITY,
                PackageMetrics.AVERAGE_COGNITIVE_COMPLEXITY, ProjectMetrics.AVERAGE_COGNITIVE_COMPLEXITY,
                ModuleMetrics.AVERAGE_CYCLOMATIC_COMPLEXITY, PackageMetrics.AVERAGE_CYCLOMATIC_COMPLEXITY,
                ProjectMetrics.AVERAGE_CYCLOMATIC_COMPLEXITY, ClassMetrics.AVERAGE_MAINTAINABILITY_INDEX,
                ClassMetrics.AVERAGE_OPERATION_COMPLEXITY, MethodMetrics.COGNITIVE_COMPLEXITY,
                MethodMetrics.CYCLOMATIC_COMPLEXITY, MethodMetrics.DESIGN_COMPLEXITY,
                MethodMetrics.ESSENTIAL_CYCLOMATIC_COMPLEXITY, MethodMetrics.MAINTAINABILITY_INDEX,
                ClassMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, ModuleMetrics.MAXIMUM_COGNITIVE_COMPLEXITY,
                PackageMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, ProjectMetrics.MAXIMUM_COGNITIVE_COMPLEXITY,
                ClassMetrics.MAXIMUM_NPATH_COMPLEXITY, ClassMetrics.MAXIMUM_OPERATION_COMPLEXITY,
                ClassMetrics.MINIMUM_MAINTAINABILITY_INDEX, MethodMetrics.NPATH_COMPLEXITY,
                ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY, ModuleMetrics.TOTAL_COGNITIVE_COMPLEXITY,
                PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, ProjectMetrics.TOTAL_COGNITIVE_COMPLEXITY,
                ModuleMetrics.TOTAL_CYCLOMATIC_COMPLEXITY, PackageMetrics.TOTAL_CYCLOMATIC_COMPLEXITY,
                ProjectMetrics.TOTAL_CYCLOMATIC_COMPLEXITY, ClassMetrics.WEIGHTED_METHOD_COMPLEXITY);
    }

    private static PrebuiltMetricProfile createDependencyProfile() {
        return PrebuiltMetricProfile.of("dependencies",
                ClassMetrics.NUM_CYCLIC_DEPENDENCIES, InterfaceMetrics.NUM_CYCLIC_DEPENDENCIES,
                PackageMetrics.NUM_CYCLIC_DEPENDENCIES, ClassMetrics.NUM_DEPENDENCIES,
                InterfaceMetrics.NUM_DEPENDENCIES, PackageMetrics.NUM_DEPENDENCY_PACKAGES,
                PackageMetrics.NUM_DEPENDENT_PACKAGES, ClassMetrics.NUM_DEPENDENTS, InterfaceMetrics.NUM_DEPENDENTS,
                ClassMetrics.NUM_PACKAGE_DEPENDENCIES, InterfaceMetrics.NUM_PACKAGE_DEPENDENCIES,
                ClassMetrics.NUM_PACKAGE_DEPENDENTS, InterfaceMetrics.NUM_PACKAGE_DEPENDENTS,
                ClassMetrics.NUM_TRANSITIVE_DEPENDENCIES, InterfaceMetrics.NUM_TRANSITIVE_DEPENDENCIES,
                PackageMetrics.NUM_TRANSITIVE_DEPENDENCY_PACKAGES, PackageMetrics.NUM_TRANSITIVE_DEPENDENT_PACKAGES,
                ClassMetrics.NUM_TRANSITIVE_DEPENDENTS, InterfaceMetrics.NUM_TRANSITIVE_DEPENDENTS);
    }

    /// The metrics of the detection strategies of Lanza and Marinescu (God Class, Feature Envy, Brain Method,
    /// Intensive and Dispersed Coupling); the rules that combine their thresholds are in the help of the profile. Then
    /// the smells that one metric shows on its own: manual type dispatch and mutable state.
    private static PrebuiltMetricProfile createDesignSmellsProfile() {
        return PrebuiltMetricProfile.of("design-smells",
                ClassMetrics.ACCESS_TO_FOREIGN_DATA, ClassMetrics.WEIGHTED_METHOD_COMPLEXITY,
                ClassMetrics.TIGHT_CLASS_COHESION, MethodMetrics.ACCESS_TO_FOREIGN_DATA,
                MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, MethodMetrics.FOREIGN_DATA_PROVIDERS,
                MethodMetrics.LINES_OF_CODE, MethodMetrics.CYCLOMATIC_COMPLEXITY, MethodMetrics.NESTING_DEPTH,
                MethodMetrics.NUM_ACCESSED_VARIABLES, MethodMetrics.COUPLING_INTENSITY,
                MethodMetrics.COUPLING_DISPERSION,
                MethodMetrics.TYPE_DISPATCH, ClassMetrics.TYPE_DISPATCH, ClassMetrics.MUTABLE_FIELD_RATIO,
                ClassMetrics.MUTABLE_STATIC_FIELDS);
    }

    /// How the code handles exceptions: the `catch` blocks that swallow or lose them, and the exceptions that methods
    /// catch and throw.
    private static PrebuiltMetricProfile createExceptionHandlingProfile() {
        return PrebuiltMetricProfile.of("exception-handling",
                MethodMetrics.EMPTY_CATCHES, ClassMetrics.EMPTY_CATCHES, MethodMetrics.LOG_ONLY_CATCHES,
                ClassMetrics.LOG_ONLY_CATCHES, MethodMetrics.RETHROWS_WITHOUT_CAUSE,
                ClassMetrics.RETHROWS_WITHOUT_CAUSE, MethodMetrics.NUM_EXCEPTIONS_CAUGHT,
                MethodMetrics.NUM_EXCEPTIONS_THROWN);
    }

    private static PrebuiltMetricProfile createFileCountProfile() {
        return PrebuiltMetricProfile.of("file-count",
                ModuleMetrics.NUM_JAVA_FILES, ProjectMetrics.NUM_JAVA_FILES);
    }

    private static PrebuiltMetricProfile createJavadocProfile() {
        return PrebuiltMetricProfile.of("javadoc-coverage",
                ClassMetrics.JAVADOC_LINES_OF_CODE, InterfaceMetrics.JAVADOC_LINES_OF_CODE,
                MethodMetrics.JAVADOC_LINES_OF_CODE, ModuleMetrics.JAVADOC_LINES_OF_CODE,
                PackageMetrics.JAVADOC_LINES_OF_CODE, ProjectMetrics.JAVADOC_LINES_OF_CODE,
                ModuleMetrics.PERCENT_CLASSES_JAVADOCED, PackageMetrics.PERCENT_CLASSES_JAVADOCED,
                ProjectMetrics.PERCENT_CLASSES_JAVADOCED, ClassMetrics.PERCENT_FIELDS_JAVADOCED,
                InterfaceMetrics.PERCENT_FIELDS_JAVADOCED, ModuleMetrics.PERCENT_FIELDS_JAVADOCED,
                PackageMetrics.PERCENT_FIELDS_JAVADOCED, ProjectMetrics.PERCENT_FIELDS_JAVADOCED,
                ClassMetrics.PERCENT_METHODS_JAVADOCED, InterfaceMetrics.PERCENT_METHODS_JAVADOCED,
                ModuleMetrics.PERCENT_METHODS_JAVADOCED, PackageMetrics.PERCENT_METHODS_JAVADOCED,
                ProjectMetrics.PERCENT_METHODS_JAVADOCED);
    }

    private static PrebuiltMetricProfile createMartinProfile() {
        return PrebuiltMetricProfile.of("martin-packaging",
                PackageMetrics.ABSTRACTNESS, PackageMetrics.AFFERENT_COUPLING, PackageMetrics.DISTANCE,
                PackageMetrics.EFFERENT_COUPLING, PackageMetrics.INSTABILITY);
    }

    private static PrebuiltMetricProfile createMoodProfile() {
        return PrebuiltMetricProfile.of("mood",
                ProjectMetrics.ATTRIBUTE_HIDING_FACTOR, ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR,
                ProjectMetrics.COUPLING_FACTOR, ProjectMetrics.METHOD_HIDING_FACTOR,
                ProjectMetrics.METHOD_INHERITANCE_FACTOR, ProjectMetrics.POLYMORPHISM_FACTOR);
    }

    private static PrebuiltMetricProfile createTestProfile() {
        return PrebuiltMetricProfile.of("junit-testing",
                ClassMetrics.NUM_TEST_ASSERTS, ModuleMetrics.NUM_TEST_ASSERTS, PackageMetrics.NUM_TEST_ASSERTS,
                ProjectMetrics.NUM_TEST_ASSERTS, ModuleMetrics.NUM_TEST_CASES, PackageMetrics.NUM_TEST_CASES,
                ProjectMetrics.NUM_TEST_CASES, ClassMetrics.NUM_TEST_METHODS, ModuleMetrics.NUM_TEST_METHODS,
                PackageMetrics.NUM_TEST_METHODS, ProjectMetrics.NUM_TEST_METHODS);
    }

    @NotNull
    @Override
    public List<Metric> getMetrics() {
        final List<Metric> metrics = new ArrayList<>(260);
        metrics.addAll(ClassMetrics.ALL);
        metrics.addAll(InterfaceMetrics.ALL);
        metrics.addAll(MethodMetrics.ALL);
        metrics.addAll(ModuleMetrics.JAVA);
        metrics.addAll(PackageMetrics.ALL);
        metrics.addAll(ProjectMetrics.JAVA);
        return metrics;
    }

    @NotNull
    @Override
    public List<PrebuiltMetricProfile> getPrebuiltProfiles() {
        return List.of(
                QuickHealthCheckProfile.create(getMetrics()),
                createChidamberKemererProfile(),
                createClassCountProfile(),
                createCodeSizeProfile(),
                createComplexityProfile(),
                createDependencyProfile(),
                createDesignSmellsProfile(),
                createExceptionHandlingProfile(),
                createFileCountProfile(),
                createJavadocProfile(),
                createMartinProfile(),
                createMoodProfile(),
                createTestProfile());
    }
}
