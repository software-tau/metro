package stau.metro.metrics.kotlin;

import com.intellij.psi.JavaElementVisitor;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.Metric;
import stau.metro.core.MethodMeasure;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;
import stau.metro.core.RunContext;
import stau.metro.metrics.aggregate.FileMeasure;
import stau.metro.metrics.aggregate.FileMeasureCalculator;
import stau.metro.metrics.aggregate.RowCountAccumulator;
import stau.metro.metrics.psi.ClassTraits;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static stau.metro.core.Aggregation.NONE;
import static stau.metro.core.Aggregation.RATIO;
import static stau.metro.core.Aggregation.SUM;
import static stau.metro.core.MetricDefinition.define;

/**
 * The Kotlin metrics (loaded only when the Kotlin plugin is present). One constant per metric.
 */
public final class KotlinMetrics {

    /**
     * A Kotlin file; a script (.kts, such as build.gradle.kts) only when the settings measure it
     * ({@link KotlinFiles#isMeasuredScript}).
     */
    private static boolean isKotlinSourceFile(PsiFile file) {
        return file instanceof KtFile ktFile && (!ktFile.isScript() || KotlinFiles.isMeasuredScript(ktFile));
    }

    public static final MetricDefinition NUM_KOTLIN_FILES_PROJECT =
            define("project.kotlin-files", MetricLevel.PROJECT, SUM,
                    m -> new FileMeasureCalculator(m, FileMeasure.FILES,
                            KotlinMetrics::isKotlinSourceFile));

    public static final MetricDefinition NUM_KOTLIN_FILES_MODULE =
            define("module.kotlin-files", MetricLevel.MODULE, SUM,
                    m -> new FileMeasureCalculator(m, FileMeasure.FILES,
                            KotlinMetrics::isKotlinSourceFile));

    public static final MetricDefinition LINES_OF_KOTLIN_PROJECT =
            define("project.kotlin-lines", MetricLevel.PROJECT, SUM,
                    m -> new FileMeasureCalculator(m, FileMeasure.LINES,
                            KotlinMetrics::isKotlinSourceFile));

    public static final MetricDefinition LINES_OF_KOTLIN_MODULE =
            define("module.kotlin-lines", MetricLevel.MODULE, SUM,
                    m -> new FileMeasureCalculator(m, FileMeasure.LINES,
                            KotlinMetrics::isKotlinSourceFile));

    // ---- Kotlin idioms ([KotlinIdioms]): Java code gives them no value, but for the extensions that a Java class
    // receives

    public static final MetricDefinition METHOD_NOT_NULL_ASSERTIONS =
            define("method.not-null-assertions", MetricLevel.METHOD, SUM, m -> new KotlinOnlyMethodMeasure());

    public static final MetricDefinition CLASS_NOT_NULL_ASSERTIONS =
            define("class.not-null-assertions", MetricLevel.CLASS, SUM, m -> new KotlinOnlyClassMeasure());

    public static final MetricDefinition METHOD_NOT_NULL_ASSERTION_DENSITY =
            define("method.not-null-assertion-density", MetricLevel.METHOD, RATIO, m -> new KotlinOnlyMethodMeasure());

    public static final MetricDefinition CLASS_NOT_NULL_ASSERTION_DENSITY =
            define("class.not-null-assertion-density", MetricLevel.CLASS, RATIO, m -> new KotlinOnlyClassMeasure());

    public static final MetricDefinition METHOD_SAFE_CALLS =
            define("method.safe-calls", MetricLevel.METHOD, SUM, m -> new KotlinOnlyMethodMeasure());

    public static final MetricDefinition CLASS_SAFE_CALLS =
            define("class.safe-calls", MetricLevel.CLASS, SUM, m -> new KotlinOnlyClassMeasure());

    public static final MetricDefinition METHOD_ELVIS_OPERATORS =
            define("method.elvis-operators", MetricLevel.METHOD, SUM, m -> new KotlinOnlyMethodMeasure());

    public static final MetricDefinition CLASS_ELVIS_OPERATORS =
            define("class.elvis-operators", MetricLevel.CLASS, SUM, m -> new KotlinOnlyClassMeasure());

    public static final MetricDefinition METHOD_SCOPE_FUNCTION_DEPTH =
            define("method.scope-function-depth", MetricLevel.METHOD, NONE, m -> new KotlinOnlyMethodMeasure());

    public static final MetricDefinition METHOD_LAMBDAS =
            define("method.lambdas", MetricLevel.METHOD, SUM, m -> new KotlinOnlyMethodMeasure());

    public static final MetricDefinition METHOD_LAMBDA_DEPTH =
            define("method.lambda-depth", MetricLevel.METHOD, NONE, m -> new KotlinOnlyMethodMeasure());

    public static final MetricDefinition CLASS_SUSPEND_FUNCTIONS =
            define("class.suspend-functions", MetricLevel.CLASS, SUM, m -> new KotlinOnlyClassMeasure());

    public static final MetricDefinition INTERFACE_SUSPEND_FUNCTIONS =
            define("interface.suspend-functions", MetricLevel.INTERFACE, SUM, m -> new KotlinOnlyClassMeasure());

    public static final MetricDefinition PACKAGE_SUSPEND_FUNCTIONS =
            define("package.suspend-functions", MetricLevel.PACKAGE, SUM, KotlinOnlyRowCount::new);

    public static final MetricDefinition MODULE_SUSPEND_FUNCTIONS =
            define("module.suspend-functions", MetricLevel.MODULE, SUM, KotlinOnlyRowCount::new);

    public static final MetricDefinition PACKAGE_EXTENSION_FUNCTIONS =
            define("package.extension-functions", MetricLevel.PACKAGE, SUM, KotlinOnlyRowCount::new);

    public static final MetricDefinition MODULE_EXTENSION_FUNCTIONS =
            define("module.extension-functions", MetricLevel.MODULE, SUM, KotlinOnlyRowCount::new);

    public static final MetricDefinition CLASS_EXTENSIONS_RECEIVED =
            define("class.extensions-received", MetricLevel.CLASS, SUM,
                    m -> new ExtensionsReceivedCalculator(ClassTraits::isMeasuredClass))
                    .requiring(KotlinExtensionReceivers.INPUT);

    public static final MetricDefinition INTERFACE_EXTENSIONS_RECEIVED =
            define("interface.extensions-received", MetricLevel.INTERFACE, SUM,
                    m -> new ExtensionsReceivedCalculator(ClassTraits::isMeasuredInterface))
                    .requiring(KotlinExtensionReceivers.INPUT);

    // ---- Kotlin coroutine risks ([KotlinCoroutines]): Java code gives them no value

    public static final MetricDefinition METHOD_GLOBAL_SCOPE_USES =
            define("method.global-scope-uses", MetricLevel.METHOD, SUM, m -> new KotlinOnlyMethodMeasure());

    public static final MetricDefinition CLASS_GLOBAL_SCOPE_USES =
            define("class.global-scope-uses", MetricLevel.CLASS, SUM, m -> new KotlinOnlyClassMeasure());

    public static final MetricDefinition PACKAGE_GLOBAL_SCOPE_USES =
            define("package.global-scope-uses", MetricLevel.PACKAGE, SUM, KotlinOnlyRowCount::new);

    public static final MetricDefinition MODULE_GLOBAL_SCOPE_USES =
            define("module.global-scope-uses", MetricLevel.MODULE, SUM, KotlinOnlyRowCount::new);

    public static final MetricDefinition PROJECT_GLOBAL_SCOPE_USES =
            define("project.global-scope-uses", MetricLevel.PROJECT, SUM, KotlinOnlyRowCount::new);

    public static final MetricDefinition METHOD_RUN_BLOCKING_CALLS =
            define("method.run-blocking-calls", MetricLevel.METHOD, SUM, m -> new KotlinOnlyMethodMeasure());

    public static final MetricDefinition CLASS_RUN_BLOCKING_CALLS =
            define("class.run-blocking-calls", MetricLevel.CLASS, SUM, m -> new KotlinOnlyClassMeasure());

    public static final MetricDefinition PACKAGE_RUN_BLOCKING_CALLS =
            define("package.run-blocking-calls", MetricLevel.PACKAGE, SUM, KotlinOnlyRowCount::new);

    public static final MetricDefinition MODULE_RUN_BLOCKING_CALLS =
            define("module.run-blocking-calls", MetricLevel.MODULE, SUM, KotlinOnlyRowCount::new);

    public static final MetricDefinition PROJECT_RUN_BLOCKING_CALLS =
            define("project.run-blocking-calls", MetricLevel.PROJECT, SUM, KotlinOnlyRowCount::new);

    public static final MetricDefinition METHOD_ASYNC_WITHOUT_AWAIT =
            define("method.async-without-await", MetricLevel.METHOD, SUM, m -> new KotlinOnlyMethodMeasure());

    public static final MetricDefinition CLASS_ASYNC_WITHOUT_AWAIT =
            define("class.async-without-await", MetricLevel.CLASS, SUM, m -> new KotlinOnlyClassMeasure());

    public static final MetricDefinition PACKAGE_ASYNC_WITHOUT_AWAIT =
            define("package.async-without-await", MetricLevel.PACKAGE, SUM, KotlinOnlyRowCount::new);

    public static final MetricDefinition MODULE_ASYNC_WITHOUT_AWAIT =
            define("module.async-without-await", MetricLevel.MODULE, SUM, KotlinOnlyRowCount::new);

    public static final MetricDefinition PROJECT_ASYNC_WITHOUT_AWAIT =
            define("project.async-without-await", MetricLevel.PROJECT, SUM, KotlinOnlyRowCount::new);

    /// The Kotlin coroutine risks, part of the Kotlin idioms.
    public static final List<MetricDefinition> COROUTINE_RISKS = List.of(
            METHOD_GLOBAL_SCOPE_USES, CLASS_GLOBAL_SCOPE_USES, PACKAGE_GLOBAL_SCOPE_USES, MODULE_GLOBAL_SCOPE_USES,
            PROJECT_GLOBAL_SCOPE_USES, METHOD_RUN_BLOCKING_CALLS, CLASS_RUN_BLOCKING_CALLS, PACKAGE_RUN_BLOCKING_CALLS,
            MODULE_RUN_BLOCKING_CALLS, PROJECT_RUN_BLOCKING_CALLS, METHOD_ASYNC_WITHOUT_AWAIT, CLASS_ASYNC_WITHOUT_AWAIT,
            PACKAGE_ASYNC_WITHOUT_AWAIT, MODULE_ASYNC_WITHOUT_AWAIT, PROJECT_ASYNC_WITHOUT_AWAIT);

    // ---- Kotlin design idioms ([KotlinDesignIdioms]): Java code gives them no value, but for the `when` expressions
    // over a Java sealed or enum type

    public static final MetricDefinition METHOD_NESTED_IMPLICIT_IT =
            define("method.nested-implicit-it", MetricLevel.METHOD, SUM, m -> new KotlinOnlyMethodMeasure());

    public static final MetricDefinition CLASS_PUBLIC_MUTABLE_STATE =
            define("class.public-mutable-state", MetricLevel.CLASS, SUM, m -> new KotlinOnlyClassMeasure());

    public static final MetricDefinition PACKAGE_PUBLIC_MUTABLE_STATE =
            define("package.public-mutable-state", MetricLevel.PACKAGE, SUM, KotlinOnlyRowCount::new);

    public static final MetricDefinition MODULE_PUBLIC_MUTABLE_STATE =
            define("module.public-mutable-state", MetricLevel.MODULE, SUM, KotlinOnlyRowCount::new);

    public static final MetricDefinition PROJECT_PUBLIC_MUTABLE_STATE =
            define("project.public-mutable-state", MetricLevel.PROJECT, SUM, KotlinOnlyRowCount::new);

    public static final MetricDefinition CLASS_WHEN_OVER_TYPE =
            define("class.when-over-type", MetricLevel.CLASS, SUM,
                    m -> new WhenOverTypeCalculator(ClassTraits::isMeasuredClass))
                    .requiring(KotlinWhenSubjects.INPUT);

    public static final MetricDefinition INTERFACE_WHEN_OVER_TYPE =
            define("interface.when-over-type", MetricLevel.INTERFACE, SUM,
                    m -> new WhenOverTypeCalculator(ClassTraits::isMeasuredInterface))
                    .requiring(KotlinWhenSubjects.INPUT);

    /// The Kotlin design idioms, part of the Kotlin idioms.
    public static final List<MetricDefinition> DESIGN_IDIOMS = List.of(
            METHOD_NESTED_IMPLICIT_IT, CLASS_PUBLIC_MUTABLE_STATE, PACKAGE_PUBLIC_MUTABLE_STATE,
            MODULE_PUBLIC_MUTABLE_STATE, PROJECT_PUBLIC_MUTABLE_STATE, CLASS_WHEN_OVER_TYPE, INTERFACE_WHEN_OVER_TYPE);

    /// The Kotlin idiom metrics, the prebuilt profile `kotlin-idioms`, the coroutine risks and the design idioms
    /// included.
    public static final List<MetricDefinition> IDIOMS = idioms();

    private static List<MetricDefinition> idioms() {
        final List<MetricDefinition> idioms = new ArrayList<>(List.of(
                METHOD_NOT_NULL_ASSERTIONS, CLASS_NOT_NULL_ASSERTIONS, METHOD_NOT_NULL_ASSERTION_DENSITY,
                CLASS_NOT_NULL_ASSERTION_DENSITY, METHOD_SAFE_CALLS, CLASS_SAFE_CALLS, METHOD_ELVIS_OPERATORS,
                CLASS_ELVIS_OPERATORS, METHOD_SCOPE_FUNCTION_DEPTH, METHOD_LAMBDAS, METHOD_LAMBDA_DEPTH,
                CLASS_SUSPEND_FUNCTIONS, INTERFACE_SUSPEND_FUNCTIONS, PACKAGE_SUSPEND_FUNCTIONS,
                MODULE_SUSPEND_FUNCTIONS, PACKAGE_EXTENSION_FUNCTIONS, MODULE_EXTENSION_FUNCTIONS,
                CLASS_EXTENSIONS_RECEIVED, INTERFACE_EXTENSIONS_RECEIVED));
        idioms.addAll(COROUTINE_RISKS);
        idioms.addAll(DESIGN_IDIOMS);
        return List.copyOf(idioms);
    }

    public static final List<MetricDefinition> ALL = all();

    private static List<MetricDefinition> all() {
        final List<MetricDefinition> all = new ArrayList<>(List.of(
                NUM_KOTLIN_FILES_PROJECT, NUM_KOTLIN_FILES_MODULE, LINES_OF_KOTLIN_PROJECT, LINES_OF_KOTLIN_MODULE));
        all.addAll(IDIOMS);
        return List.copyOf(all);
    }

    /// The Java computation of a method metric of Kotlin only: a Java method has no value.
    static final class KotlinOnlyMethodMeasure implements MethodMeasure {

        @Override
        public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        }
    }

    /// The Java computation of a class or interface metric of Kotlin only: a Java class has no value.
    static final class KotlinOnlyClassMeasure implements ClassMeasure {

        @Override
        public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        }
    }

    /// The Java computation of `class.extensions-received` and `interface.extensions-received`: the extension
    /// functions of the Kotlin files of the run whose receiver is the Java class ([KotlinExtensionReceivers]).
    static final class ExtensionsReceivedCalculator implements ClassMeasure {

        private final Predicate<PsiClass> measured;

        ExtensionsReceivedCalculator(Predicate<PsiClass> measured) {
            this.measured = measured;
        }

        @Override
        public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
            if (measured.test(aClass)) {
                out.value(context.get(KotlinExtensionReceivers.INPUT).extensionsOf(aClass));
            }
        }
    }

    /// The Java computation of `class.when-over-type` and `interface.when-over-type`: for a Java sealed or enum class or
    /// interface, the `when` expressions of the Kotlin files of the run over it ([KotlinWhenSubjects]); any other Java
    /// class has no value.
    static final class WhenOverTypeCalculator implements ClassMeasure {

        private final Predicate<PsiClass> measured;

        WhenOverTypeCalculator(Predicate<PsiClass> measured) {
            this.measured = measured;
        }

        @Override
        public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
            if (measured.test(aClass) && KotlinWhenSubjects.isSealedOrEnum(aClass)) {
                out.value(context.get(KotlinWhenSubjects.INPUT).whensOver(aClass));
            }
        }
    }

    /// The accumulator of a package or module metric of Kotlin only: a Kotlin file gives its rows through the
    /// contribution of the metric ([KotlinContributions]); any other file gives none.
    static final class KotlinOnlyRowCount extends RowCountAccumulator {

        KotlinOnlyRowCount(Metric metric) {
            super(metric);
        }

        @Override
        protected boolean acceptsFile(@NotNull PsiFile file) {
            return !(file instanceof PsiJavaFile);
        }

        @Override
        protected PsiElementVisitor createVisitor() {
            // a Java visitor visits no file of another language, and the Kotlin ones go to the contribution
            return new JavaElementVisitor() {
            };
        }
    }

    private KotlinMetrics() {
    }
}
