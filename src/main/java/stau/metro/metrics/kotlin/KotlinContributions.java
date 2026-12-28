package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.kdoc.psi.api.KDoc;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtClassBody;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtLambdaExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import stau.metro.core.MetricDefinition;
import stau.metro.core.RowContribution;
import stau.metro.core.RunContext;
import stau.metro.metrics.dependency.ClassReferenceCache;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.psi.CommentLineCounter;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.metrics.psi.TestSources;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;

/// What the Kotlin files add to the rows of each covered package, module or project metric, by metric id. The
/// cyclomatic contributions go through the method rows of the file ([KotlinRows#methods]) and do with each declaration
/// what the Java visitor of the accumulator of its metric does with a `PsiMethod`; the counts of classes, methods and
/// lambdas walk the file, since they also count what has no row.
final class KotlinContributions {

    // As TotalCyclomaticComplexityCalculator: the cyclomatic complexity of each method that is not abstract
    private static final RowContribution TOTAL_CYCLOMATIC_COMPLEXITY = (file, context, tally) -> {
        for (final KtDeclaration method : KotlinRows.methods((KtFile) file)) {
            if (!KotlinComputations.isAbstract(method)) {
                tally.addRows(method);
                tally.add(method, KotlinCyclomaticComplexity.calculate(method));
            }
        }
    };

    // As AverageCyclomaticComplexityCalculator: the same sum over the number of methods that are not abstract
    private static final RowContribution AVERAGE_CYCLOMATIC_COMPLEXITY = (file, context, tally) -> {
        for (final KtDeclaration method : KotlinRows.methods((KtFile) file)) {
            if (!KotlinComputations.isAbstract(method)) {
                tally.addRows(method);
                tally.add(method, KotlinCyclomaticComplexity.calculate(method));
                tally.addDenominator(method, 1);
            }
        }
    };

    // As TotalCognitiveComplexityCalculator and MaximumCognitiveComplexityCalculator: the cognitive complexity of each
    // method that is not abstract (the accumulator of the total adds it up, that of the maximum keeps the highest)
    private static final RowContribution COGNITIVE_COMPLEXITY = (file, context, tally) -> {
        for (final KtDeclaration method : KotlinRows.methods((KtFile) file)) {
            if (!KotlinComputations.isAbstract(method)) {
                tally.addRows(method);
                tally.add(method, KotlinCognitiveComplexity.calculate(method));
            }
        }
    };

    // As AverageCognitiveComplexityCalculator: the same sum over the number of methods that are not abstract
    private static final RowContribution AVERAGE_COGNITIVE_COMPLEXITY = (file, context, tally) -> {
        for (final KtDeclaration method : KotlinRows.methods((KtFile) file)) {
            if (!KotlinComputations.isAbstract(method)) {
                tally.addRows(method);
                tally.add(method, KotlinCognitiveComplexity.calculate(method));
                tally.addDenominator(method, 1);
            }
        }
    };

    // As ClassCountCalculator: every class, object and interface of the file, `object` expressions and local classes
    // included, counts for its package, module or project when the kind accepts it; the entries of an enum do not
    // (they are the enum constant bodies of Java). Every class gives its row, even when it adds nothing.
    private static RowContribution classCount(Predicate<KtClassOrObject> kind) {
        return classCount((aClass, context) -> kind.test(aClass));
    }

    // The same, for the kinds that need the context of the run (the inheritors)
    private static RowContribution classCount(BiPredicate<KtClassOrObject, RunContext> kind) {
        // the classes of the file are found once per file and run, in the cache of the file in progress, and not once
        // per metric: about fifty metrics count classes
        return (file, context, tally) -> {
            for (final KtClassOrObject aClass : KotlinComputations.FileRows.of(file, context).allClasses()) {
                tally.addRows(aClass);
                if (kind.test(aClass, context)) {
                    tally.add(aClass, 1);
                }
            }
        };
    }

    // As MethodCountCalculator: every Kotlin file gives its package, module or project a row, and every method that
    // is not inside another one counts, the `<init>` rows (the constructor that Java counts) included. What is declared in the body of a function (local functions, the members of
    // `object` expressions and of local classes) is part of it, as the methods of the anonymous and the local classes
    // declared in a method are for Java; the members of an `object` expression in a property or an `init` block
    // count, as those of an anonymous class in a field or an initializer block do for Java.
    private static final RowContribution METHODS = (file, context, tally) -> {
        tally.addRows(file);
        file.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (KotlinRows.isMethodKind(element)) {
                    // not into the body: what is declared there is part of the function
                    if (isMethod(element)) {
                        tally.add(element, 1);
                    }
                    return;
                }
                super.visitElement(element);
            }
        });
        for (final KtClassOrObject aClass : KotlinRows.classes((KtFile) file)) {
            if (KotlinRows.hasInitRow(aClass)) {
                tally.add(aClass, 1);
            }
        }
    };

    // As NumLambdasPackageCalculator: every lambda and anonymous function of the file, wherever it is
    private static final RowContribution LAMBDAS = (file, context, tally) -> {
        tally.addRows(file);
        file.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof KtLambdaExpression || isAnonymousFunction(element)) {
                    tally.add(element, 1);
                }
                super.visitElement(element);
            }
        });
    };

    // As JavadocLinesCalculator: every Kotlin file gives its package, module or project a row, and every line of the
    // file with a KDoc counts once, wherever it is
    private static final RowContribution DOC_LINES = (file, context, tally) -> {
        tally.addRows(file);
        final CommentLineCounter docLines = new CommentLineCounter(file);
        file.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof KDoc doc) {
                    tally.add(doc, docLines.add(doc));
                } else {
                    super.visitElement(element);
                }
            }
        });
    };

    // As PercentJavadocedCalculator: the share of the counted elements that have a KDoc. `perFile` is
    // Rows.PER_JAVA_FILE, for the module: every file gives its row, even with nothing to count; otherwise
    // (Rows.PER_COUNTED_ELEMENT) each counted element gives the rows of its package or project.
    private static RowContribution docCoverage(boolean perFile, Function<KtFile, List<KtDeclaration>> counted) {
        return (file, context, tally) -> {
            if (perFile) {
                tally.addRows(file);
            }
            for (final KtDeclaration element : counted.apply((KtFile) file)) {
                if (!perFile) {
                    tally.addRows(element);
                }
                tally.addDenominator(element, 1);
                if (KotlinComments.isDocumented(element)) {
                    tally.add(element, 1);
                }
            }
        };
    }

    // As MethodCountCalculator with JUnitElements::isTestMethod: every Kotlin file gives its package, module or
    // project a row, and every method row that is a test method counts, the top-level functions included; a
    // `@TestFactory` counts once for each dynamic test written in it; and the tests of each Kotest or Spek spec, which
    // are lambdas and have no method row, count for its class (KotlinSpecs)
    private static final RowContribution TEST_METHODS = (file, context, tally) -> {
        tally.addRows(file);
        for (final KtDeclaration method : KotlinRows.methods((KtFile) file)) {
            final int tests = KotlinTests.testCount(method);
            if (tests > 0) {
                tally.add(method, tests);
            }
        }
        for (final KtClassOrObject aClass : KotlinRows.classes((KtFile) file)) {
            final int tests = KotlinSpecs.of(aClass).tests();
            if (tests > 0) {
                tally.add(aClass, tests);
            }
        }
    };

    // As TestAssertCountCalculator: every Kotlin file gives its row, and the assertion calls of each test method row
    // count, and those of the tests of each Kotest or Spek spec, for its class
    private static final RowContribution TEST_ASSERTIONS = (file, context, tally) -> {
        tally.addRows(file);
        for (final KtDeclaration method : KotlinRows.methods((KtFile) file)) {
            if (KotlinTests.isTestMethod(method)) {
                tally.add(method, KotlinTests.assertions(method));
            }
        }
        for (final KtClassOrObject aClass : KotlinRows.classes((KtFile) file)) {
            final int assertions = KotlinSpecs.of(aClass).assertions();
            if (assertions > 0) {
                tally.add(aClass, assertions);
            }
        }
    };

    // As EncapsulationRatioCalculator: every class with a row outside the tests gives its package or module a row and
    // counts in the denominator; it is encapsulated if it is `private` or if the cache says of its node that no code
    // outside its package or module uses it. A class without a node does not count; the file class has no row.
    private static RowContribution encapsulation(BiPredicate<ClassReferenceCache, PsiClass> isUsedOutside) {
        return (file, context, tally) -> {
            final Map<PsiElement, PsiClass> nodes = KotlinGraph.nodes((KtFile) file);
            for (final KtClassOrObject aClass : KotlinRows.classes((KtFile) file)) {
                final PsiClass node = nodes.get(aClass);
                if (node == null || TestSources.isTest(aClass)) {
                    continue;
                }
                tally.addRows(aClass);
                tally.addDenominator(aClass, 1);
                if (aClass.hasModifier(KtTokens.PRIVATE_KEYWORD)
                        || !isUsedOutside.test(context.get(ClassReferenceCache.INPUT), node)) {
                    tally.add(aClass, 1);
                }
            }
        };
    }

    // JavadocTarget.CLASSES: every class with a row
    private static List<KtDeclaration> classesOf(KtFile file) {
        return new ArrayList<>(KotlinRows.classes(file));
    }

    // JavadocTarget.METHODS: the functions and constructors of the body of each class with a row, and the top-level
    // functions
    private static List<KtDeclaration> methodsOf(KtFile file) {
        final List<KtDeclaration> methods = new ArrayList<>();
        for (final KtClassOrObject aClass : KotlinRows.classes(file)) {
            methods.addAll(KotlinComments.documentableMethods(aClass));
        }
        for (final KtDeclaration declaration : KotlinRows.declarationsOf(file)) {
            if (declaration instanceof KtNamedFunction function && function.getName() != null) {
                methods.add(declaration);
            }
        }
        return methods;
    }

    // JavadocTarget.FIELDS: the properties of each class with a row, and the top-level properties
    private static List<KtDeclaration> fieldsOf(KtFile file) {
        final List<KtDeclaration> fields = new ArrayList<>();
        for (final KtClassOrObject aClass : KotlinRows.classes(file)) {
            fields.addAll(KotlinComments.documentableFields(aClass));
        }
        for (final KtDeclaration declaration : KotlinRows.declarationsOf(file)) {
            if (declaration instanceof KtProperty) {
                fields.add(declaration);
            }
        }
        return fields;
    }

    // A method of the kind of the rows (see KotlinRows#isMethodKind) declared in the file (in the body of a script) or
    // in the body of a class, object or enum entry; not a local function
    private static boolean isMethod(PsiElement element) {
        return switch (element) {
            case KtNamedFunction function -> isMember(function.getParent());
            case KtPropertyAccessor accessor -> accessor.getParent() instanceof KtProperty property
                    && isMember(property.getParent());
            default -> true;
        };
    }

    private static boolean isMember(PsiElement container) {
        return KotlinRows.isTopLevelContainer(container) || container instanceof KtClassBody;
    }

    // A function without a name that is not a declaration of the file or of a class: `fun(x: Int) { }`
    static boolean isAnonymousFunction(PsiElement element) {
        return element instanceof KtNamedFunction function && function.getName() == null
                && !isMember(function.getParent());
    }

    private static final Map<String, RowContribution> CONTRIBUTIONS = new HashMap<>();

    static {
        register(TOTAL_CYCLOMATIC_COMPLEXITY, PackageMetrics.TOTAL_CYCLOMATIC_COMPLEXITY,
                ModuleMetrics.TOTAL_CYCLOMATIC_COMPLEXITY, ProjectMetrics.TOTAL_CYCLOMATIC_COMPLEXITY);
        register(AVERAGE_CYCLOMATIC_COMPLEXITY, PackageMetrics.AVERAGE_CYCLOMATIC_COMPLEXITY,
                ModuleMetrics.AVERAGE_CYCLOMATIC_COMPLEXITY, ProjectMetrics.AVERAGE_CYCLOMATIC_COMPLEXITY);
        register(COGNITIVE_COMPLEXITY, PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY,
                ModuleMetrics.TOTAL_COGNITIVE_COMPLEXITY, ProjectMetrics.TOTAL_COGNITIVE_COMPLEXITY);
        register(AVERAGE_COGNITIVE_COMPLEXITY, PackageMetrics.AVERAGE_COGNITIVE_COMPLEXITY,
                ModuleMetrics.AVERAGE_COGNITIVE_COMPLEXITY, ProjectMetrics.AVERAGE_COGNITIVE_COMPLEXITY);
        register(COGNITIVE_COMPLEXITY, PackageMetrics.MAXIMUM_COGNITIVE_COMPLEXITY,
                ModuleMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, ProjectMetrics.MAXIMUM_COGNITIVE_COMPLEXITY);
        register(classCount(KotlinClassKinds.ALL), PackageMetrics.NUM_CLASSES, PackageMetrics.NUM_CLASSES_RECURSIVE,
                ModuleMetrics.NUM_CLASSES, ProjectMetrics.NUM_CLASSES);
        register(classCount(KotlinClassKinds.ABSTRACT), PackageMetrics.NUM_ABSTRACT_CLASSES,
                PackageMetrics.NUM_ABSTRACT_CLASSES_RECURSIVE, ModuleMetrics.NUM_ABSTRACT_CLASSES,
                ProjectMetrics.NUM_ABSTRACT_CLASSES);
        register(classCount(KotlinClassKinds.CONCRETE), PackageMetrics.NUM_CONCRETE_CLASSES,
                PackageMetrics.NUM_CONCRETE_CLASSES_RECURSIVE, ModuleMetrics.NUM_CONCRETE_CLASSES,
                ProjectMetrics.NUM_CONCRETE_CLASSES);
        register(classCount(KotlinClassKinds.ENUM), PackageMetrics.NUM_ENUM_CLASSES,
                PackageMetrics.NUM_ENUM_CLASSES_RECURSIVE, ModuleMetrics.NUM_ENUM_CLASSES,
                ProjectMetrics.NUM_ENUM_CLASSES);
        register(classCount(KotlinClassKinds.ANNOTATION), PackageMetrics.NUM_ANNOTATION_CLASSES,
                PackageMetrics.NUM_ANNOTATION_CLASSES_RECURSIVE, ModuleMetrics.NUM_ANNOTATION_CLASSES,
                ProjectMetrics.NUM_ANNOTATION_CLASSES);
        register(classCount(KotlinClassKinds.INTERFACE), PackageMetrics.NUM_INTERFACES,
                PackageMetrics.NUM_INTERFACES_RECURSIVE, ModuleMetrics.NUM_INTERFACES, ProjectMetrics.NUM_INTERFACES);
        register(classCount(KotlinClassKinds.TOP_LEVEL_CLASS), PackageMetrics.NUM_TOP_LEVEL_CLASSES,
                PackageMetrics.NUM_TOP_LEVEL_CLASSES_RECURSIVE, ModuleMetrics.NUM_TOP_LEVEL_CLASSES,
                ProjectMetrics.NUM_TOP_LEVEL_CLASSES);
        register(classCount(KotlinClassKinds.TOP_LEVEL_INTERFACE), PackageMetrics.NUM_TOP_LEVEL_INTERFACES,
                PackageMetrics.NUM_TOP_LEVEL_INTERFACES_RECURSIVE, ModuleMetrics.NUM_TOP_LEVEL_INTERFACES,
                ProjectMetrics.NUM_TOP_LEVEL_INTERFACES);
        register(classCount(KotlinClassKinds.PRODUCT), PackageMetrics.NUM_PRODUCT_CLASSES,
                PackageMetrics.NUM_PRODUCT_CLASSES_RECURSIVE, ModuleMetrics.NUM_PRODUCT_CLASSES,
                ProjectMetrics.NUM_PRODUCT_CLASSES);
        register(classCount(KotlinClassKinds.ANONYMOUS), PackageMetrics.NUM_ANONYMOUS_CLASSES);
        register(classCount(KotlinClassKinds::isRoot), PackageMetrics.NUM_ROOT_CLASSES,
                PackageMetrics.NUM_ROOT_CLASSES_RECURSIVE, ModuleMetrics.NUM_ROOT_CLASSES,
                ProjectMetrics.NUM_ROOT_CLASSES);
        register(classCount(KotlinClassKinds::isLeaf), PackageMetrics.NUM_LEAF_CLASSES,
                PackageMetrics.NUM_LEAF_CLASSES_RECURSIVE, ModuleMetrics.NUM_LEAF_CLASSES,
                ProjectMetrics.NUM_LEAF_CLASSES);
        register(LAMBDAS, PackageMetrics.NUM_LAMBDAS);
        register(DOC_LINES, PackageMetrics.JAVADOC_LINES_OF_CODE, PackageMetrics.JAVADOC_LINES_OF_CODE_RECURSIVE,
                ModuleMetrics.JAVADOC_LINES_OF_CODE, ProjectMetrics.JAVADOC_LINES_OF_CODE);
        register(docCoverage(false, KotlinContributions::classesOf), PackageMetrics.PERCENT_CLASSES_JAVADOCED,
                PackageMetrics.PERCENT_CLASSES_JAVADOCED_RECURSIVE, ProjectMetrics.PERCENT_CLASSES_JAVADOCED);
        register(docCoverage(true, KotlinContributions::classesOf), ModuleMetrics.PERCENT_CLASSES_JAVADOCED);
        register(docCoverage(false, KotlinContributions::methodsOf), PackageMetrics.PERCENT_METHODS_JAVADOCED,
                PackageMetrics.PERCENT_METHODS_JAVADOCED_RECURSIVE, ProjectMetrics.PERCENT_METHODS_JAVADOCED);
        register(docCoverage(true, KotlinContributions::methodsOf), ModuleMetrics.PERCENT_METHODS_JAVADOCED);
        register(docCoverage(false, KotlinContributions::fieldsOf), PackageMetrics.PERCENT_FIELDS_JAVADOCED,
                PackageMetrics.PERCENT_FIELDS_JAVADOCED_RECURSIVE, ProjectMetrics.PERCENT_FIELDS_JAVADOCED);
        register(docCoverage(true, KotlinContributions::fieldsOf), ModuleMetrics.PERCENT_FIELDS_JAVADOCED);
        register(classCount(KotlinClassKinds.TEST), PackageMetrics.NUM_TEST_CLASSES,
                PackageMetrics.NUM_TEST_CLASSES_RECURSIVE, ModuleMetrics.NUM_TEST_CLASSES,
                ProjectMetrics.NUM_TEST_CLASSES);
        register(classCount(KotlinClassKinds.TEST_CASE), PackageMetrics.NUM_TEST_CASES,
                PackageMetrics.NUM_TEST_CASES_RECURSIVE, ModuleMetrics.NUM_TEST_CASES,
                ProjectMetrics.NUM_TEST_CASES);
        register(TEST_METHODS, PackageMetrics.NUM_TEST_METHODS, PackageMetrics.NUM_TEST_METHODS_RECURSIVE,
                ModuleMetrics.NUM_TEST_METHODS, ProjectMetrics.NUM_TEST_METHODS);
        register(TEST_ASSERTIONS, PackageMetrics.NUM_TEST_ASSERTS, PackageMetrics.NUM_TEST_ASSERTS_RECURSIVE,
                ModuleMetrics.NUM_TEST_ASSERTS, ProjectMetrics.NUM_TEST_ASSERTS);
        register(encapsulation(ClassReferenceCache::isUsedOutsideItsPackage), PackageMetrics.ENCAPSULATION_RATIO);
        register(encapsulation(ClassReferenceCache::isUsedOutsideItsModule), ModuleMetrics.ENCAPSULATION_RATIO);
        register(KotlinIdioms.SUSPEND_FUNCTIONS, KotlinMetrics.PACKAGE_SUSPEND_FUNCTIONS,
                KotlinMetrics.MODULE_SUSPEND_FUNCTIONS);
        register(KotlinIdioms.EXTENSION_FUNCTIONS, KotlinMetrics.PACKAGE_EXTENSION_FUNCTIONS,
                KotlinMetrics.MODULE_EXTENSION_FUNCTIONS);
        register(KotlinCoroutines.GLOBAL_SCOPE_USES, KotlinMetrics.PACKAGE_GLOBAL_SCOPE_USES,
                KotlinMetrics.MODULE_GLOBAL_SCOPE_USES, KotlinMetrics.PROJECT_GLOBAL_SCOPE_USES);
        register(KotlinCoroutines.RUN_BLOCKING_CALLS, KotlinMetrics.PACKAGE_RUN_BLOCKING_CALLS,
                KotlinMetrics.MODULE_RUN_BLOCKING_CALLS, KotlinMetrics.PROJECT_RUN_BLOCKING_CALLS);
        register(KotlinCoroutines.ASYNC_WITHOUT_AWAIT, KotlinMetrics.PACKAGE_ASYNC_WITHOUT_AWAIT,
                KotlinMetrics.MODULE_ASYNC_WITHOUT_AWAIT, KotlinMetrics.PROJECT_ASYNC_WITHOUT_AWAIT);
        register(KotlinDesignIdioms.PUBLIC_MUTABLE_STATE, KotlinMetrics.PACKAGE_PUBLIC_MUTABLE_STATE,
                KotlinMetrics.MODULE_PUBLIC_MUTABLE_STATE, KotlinMetrics.PROJECT_PUBLIC_MUTABLE_STATE);
        register(METHODS, PackageMetrics.NUM_METHODS, PackageMetrics.NUM_METHODS_RECURSIVE, ModuleMetrics.NUM_METHODS,
                ProjectMetrics.NUM_METHODS);
        register(KotlinCodeSmells.MUTABLE_FIELD_RATIO, PackageMetrics.MUTABLE_FIELD_RATIO,
                ModuleMetrics.MUTABLE_FIELD_RATIO, ProjectMetrics.MUTABLE_FIELD_RATIO);
    }

    private static void register(RowContribution contribution, MetricDefinition... metrics) {
        for (final MetricDefinition metric : metrics) {
            CONTRIBUTIONS.put(metric.getId(), contribution);
        }
    }

    private KotlinContributions() {
    }

    /// The contribution of the Kotlin files to the metric, or `null` if the metric has none.
    static @Nullable RowContribution contribution(@NotNull String metricId) {
        return CONTRIBUTIONS.get(metricId);
    }
}
