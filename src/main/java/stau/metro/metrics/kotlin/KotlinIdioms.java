package stau.metro.metrics.kotlin;

import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.name.FqName;
import org.jetbrains.kotlin.psi.KtAnnotatedExpression;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtLabeledExpression;
import org.jetbrains.kotlin.psi.KtLambdaExpression;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtParenthesizedExpression;
import org.jetbrains.kotlin.psi.KtPostfixExpression;
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression;
import org.jetbrains.kotlin.psi.KtValueArgument;
import stau.metro.core.LanguageMeasure;
import stau.metro.core.RowContribution;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

/// The Kotlin idiom metrics ([KotlinMetrics#IDIOMS]): what only Kotlin code has, the null-safety operators, nested
/// scope functions, lambdas, `suspend` and extension functions. Their definitions are those of the plan
/// (`docs/plans/2026-12-04-kotlin-idiom-metrics.md`) and of the help. The rows are those of [KotlinRows] with the keys
/// of [KotlinKeys]; only the scope functions and the receivers of extensions are resolved ([KotlinTargets]), and the
/// walks use no recursion.
///
/// The code of a method row is its [KotlinCode]: all that is written in it, its lambdas, local functions, local
/// classes and object expressions included, and for an `<init>` row the initialization code of its class, without the
/// members of its object expressions and local classes, which have rows of their own. The code of a class row is that
/// of the class itself: its functions, accessors, initializers and the bodies of its enum entries, but not the code of
/// a nested class that has a row of its own. The file class row ([KotlinRows#hasFileClassRow]) has the class values
/// too, over its code: the top-level functions and properties of the file ([KotlinCode#ofFileClass]).
final class KotlinIdioms {

    /// The functions of the standard library that are scope functions, by simple name: `kotlin.let` and the like.
    static final Set<String> SCOPE_FUNCTIONS = Set.of("let", "run", "with", "apply", "also");

    private static final String STANDARD_LIBRARY_PACKAGE = "kotlin";

    private KotlinIdioms() {
    }

    private static final Map<String, Supplier<LanguageMeasure>> MEASURES = Map.ofEntries(
            Map.entry(KotlinMetrics.METHOD_NOT_NULL_ASSERTIONS.getId(),
                    () -> KotlinComputations.codeMeasure(KotlinIdioms::notNullAssertions)),
            Map.entry(KotlinMetrics.METHOD_SAFE_CALLS.getId(),
                    () -> KotlinComputations.codeMeasure(KotlinIdioms::safeCalls)),
            Map.entry(KotlinMetrics.METHOD_ELVIS_OPERATORS.getId(),
                    () -> KotlinComputations.codeMeasure(KotlinIdioms::elvisOperators)),
            Map.entry(KotlinMetrics.METHOD_NOT_NULL_ASSERTION_DENSITY.getId(),
                    KotlinIdioms::methodDensityMeasure),
            Map.entry(KotlinMetrics.METHOD_SCOPE_FUNCTION_DEPTH.getId(),
                    () -> KotlinComputations.codeMeasure(KotlinIdioms::scopeFunctionDepth)),
            Map.entry(KotlinMetrics.METHOD_LAMBDAS.getId(),
                    () -> KotlinComputations.codeMeasure(KotlinIdioms::lambdas)),
            Map.entry(KotlinMetrics.METHOD_LAMBDA_DEPTH.getId(),
                    () -> KotlinComputations.codeMeasure(KotlinIdioms::lambdaDepth)),
            Map.entry(KotlinMetrics.CLASS_NOT_NULL_ASSERTIONS.getId(),
                    () -> classCodeMeasure(KotlinIdioms::isNotNullAssertion)),
            Map.entry(KotlinMetrics.CLASS_SAFE_CALLS.getId(),
                    () -> classCodeMeasure(KotlinIdioms::isSafeCall)),
            Map.entry(KotlinMetrics.CLASS_ELVIS_OPERATORS.getId(),
                    () -> classCodeMeasure(KotlinIdioms::isElvis)),
            Map.entry(KotlinMetrics.CLASS_NOT_NULL_ASSERTION_DENSITY.getId(),
                    KotlinIdioms::classDensityMeasure),
            Map.entry(KotlinMetrics.CLASS_SUSPEND_FUNCTIONS.getId(),
                    () -> suspendFunctionsMeasure(KotlinComputations::isMeasuredClass, true)),
            Map.entry(KotlinMetrics.INTERFACE_SUSPEND_FUNCTIONS.getId(),
                    () -> suspendFunctionsMeasure(KotlinComputations::isMeasuredInterface, false)),
            Map.entry(KotlinMetrics.CLASS_EXTENSIONS_RECEIVED.getId(),
                    () -> extensionsReceivedMeasure(KotlinComputations::isMeasuredClass)),
            Map.entry(KotlinMetrics.INTERFACE_EXTENSIONS_RECEIVED.getId(),
                    () -> extensionsReceivedMeasure(KotlinComputations::isMeasuredInterface)));

    /// A new computation of an idiom metric for one run, or `null` if the metric is not one of the method, class or
    /// interface idiom metrics.
    static @Nullable LanguageMeasure measure(@NotNull String metricId) {
        final Supplier<LanguageMeasure> measure = MEASURES.get(metricId);
        return measure == null ? null : measure.get();
    }

    /// `package.suspend-functions` and `module.suspend-functions`: every Kotlin file gives its package or module a
    /// row, and each of its method rows that is a `suspend` function counts.
    static final RowContribution SUSPEND_FUNCTIONS = (file, context, tally) -> {
        tally.addRows(file);
        for (final KtDeclaration method : KotlinRows.methods((KtFile) file)) {
            if (isSuspend(method)) {
                tally.add(method, 1);
            }
        }
    };

    /// `package.extension-functions` and `module.extension-functions`: every Kotlin file gives its package or module
    /// a row, and each of its method rows that is an extension function counts.
    static final RowContribution EXTENSION_FUNCTIONS = (file, context, tally) -> {
        tally.addRows(file);
        for (final KtDeclaration method : KotlinRows.methods((KtFile) file)) {
            if (isExtension(method)) {
                tally.add(method, 1);
            }
        }
    };

    /// The `!!` of the code of the method row.
    static int notNullAssertions(@NotNull KtDeclaration method) {
        return collect(KotlinCode.of(method), KotlinIdioms::isNotNullAssertion).size();
    }

    /// The `?.` of the code of the method row.
    static int safeCalls(@NotNull KtDeclaration method) {
        return collect(KotlinCode.of(method), KotlinIdioms::isSafeCall).size();
    }

    /// The `?:` of the code of the method row.
    static int elvisOperators(@NotNull KtDeclaration method) {
        return collect(KotlinCode.of(method), KotlinIdioms::isElvis).size();
    }

    /// The lambdas and anonymous functions of the code of the method row.
    static int lambdas(@NotNull KtDeclaration method) {
        return collect(KotlinCode.of(method), KotlinIdioms::isLambda).size();
    }

    /// The deepest chain of lambdas and anonymous functions of the method row, each inside the previous one; 0
    /// without any.
    static int lambdaDepth(@NotNull KtDeclaration method) {
        final KotlinCode code = KotlinCode.of(method);
        return maxDepth(code, collect(code, KotlinIdioms::isLambda));
    }

    /// The deepest chain of scope function calls of the method row, each inside a lambda passed to the previous one;
    /// 0 without any. A scope function call ([#isScopeFunctionCall]) is a level through its lambdas: what is written
    /// in them is nested in it, what is written in its receiver or after it in a chain is not.
    static int scopeFunctionDepth(@NotNull KtDeclaration method) {
        final KotlinCode code = KotlinCode.of(method);
        final Set<PsiElement> scopes = new HashSet<>();
        code.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (code.skips(element)) {
                    return;
                }
                if (element instanceof KtCallExpression call) {
                    final List<KtLambdaExpression> lambdas = lambdasOf(call);
                    if (!lambdas.isEmpty() && isScopeFunctionCall(call)) {
                        scopes.addAll(lambdas);
                    }
                }
                super.visitElement(element);
            }
        });
        return maxDepth(code, scopes);
    }

    /// Whether the call is that of a scope function of the standard library: its callee is one of the simple names of
    /// [#SCOPE_FUNCTIONS], or an alias that an import gives to one ([KotlinImports#namesOf]), and it resolves to the
    /// function of that name of the package `kotlin` (`kotlin.let`...), not to a function of the project or of another
    /// library with the same name. Only a call with one of those names is resolved.
    static boolean isScopeFunctionCall(@NotNull KtCallExpression call) {
        if (!(call.getCalleeExpression() instanceof KtNameReferenceExpression callee)) {
            return false;
        }
        for (final String name : KotlinImports.namesOf(callee)) {
            if (SCOPE_FUNCTIONS.contains(name)
                    && KotlinTargets.of(callee).stream().anyMatch(target -> isStandardFunction(target, name))) {
                return true;
            }
        }
        return false;
    }

    /// The `suspend` functions among the method rows.
    static int suspendFunctions(@NotNull List<KtDeclaration> methods) {
        int suspend = 0;
        for (final KtDeclaration method : methods) {
            if (isSuspend(method)) {
                suspend++;
            }
        }
        return suspend;
    }

    /// Whether the method row is a function with the `suspend` modifier.
    static boolean isSuspend(@NotNull KtDeclaration method) {
        return method instanceof KtNamedFunction function && function.hasModifier(KtTokens.SUSPEND_KEYWORD);
    }

    /// Whether the method row is an extension function: a function with a receiver type.
    static boolean isExtension(@NotNull KtDeclaration method) {
        return method instanceof KtNamedFunction function && function.getReceiverTypeReference() != null;
    }

    /// Whether the element is a lambda expression or an anonymous function (`fun(x: Int) = x`), as `package.lambdas`
    /// counts them ([KotlinContributions#isAnonymousFunction]).
    static boolean isLambda(@NotNull PsiElement element) {
        return element instanceof KtLambdaExpression || KotlinContributions.isAnonymousFunction(element);
    }

    private static boolean isNotNullAssertion(PsiElement element) {
        return element instanceof KtPostfixExpression postfix && postfix.getOperationToken() == KtTokens.EXCLEXCL;
    }

    private static boolean isSafeCall(PsiElement element) {
        return element instanceof KtSafeQualifiedExpression;
    }

    private static boolean isElvis(PsiElement element) {
        return element instanceof KtBinaryExpression binary && KotlinCyclomaticComplexity.isElvis(binary);
    }

    // A function `name` of the package `kotlin`: a Kotlin declaration (of the sources or the decompiled library) by its
    // qualified name, or a method that Java sees of a class of that package
    private static boolean isStandardFunction(PsiElement target, String name) {
        if (target instanceof KtNamedFunction function) {
            final FqName fqName = function.getFqName();
            return fqName != null && fqName.asString().equals(STANDARD_LIBRARY_PACKAGE + '.' + name);
        }
        if (target instanceof PsiMethod method && method.getName().equals(name)) {
            final PsiClass owner = method.getContainingClass();
            final String qualifiedName = owner == null ? null : owner.getQualifiedName();
            return qualifiedName != null && StringUtil.getPackageName(qualifiedName).equals(STANDARD_LIBRARY_PACKAGE);
        }
        return false;
    }

    // The lambdas passed to the call, in parentheses or after them, through labels, annotations and parentheses
    private static List<KtLambdaExpression> lambdasOf(KtCallExpression call) {
        final List<KtLambdaExpression> lambdas = new ArrayList<>();
        for (final KtValueArgument argument : call.getValueArguments()) {
            KtExpression expression = argument.getArgumentExpression();
            while (true) {
                if (expression instanceof KtLabeledExpression labeled) {
                    expression = labeled.getBaseExpression();
                } else if (expression instanceof KtAnnotatedExpression annotated) {
                    expression = annotated.getBaseExpression();
                } else if (expression instanceof KtParenthesizedExpression parenthesized) {
                    expression = parenthesized.getExpression();
                } else {
                    break;
                }
            }
            if (expression instanceof KtLambdaExpression lambda) {
                lambdas.add(lambda);
            }
        }
        return lambdas;
    }

    // The deepest chain of the levels of the code, each counted with those that enclose it, up to a boundary of the
    // code (KotlinCode#isBoundary)
    private static int maxDepth(KotlinCode code, Set<PsiElement> levels) {
        int max = 0;
        for (final PsiElement level : levels) {
            int depth = 1;
            for (PsiElement parent = level.getParent(); parent != null && !code.isBoundary(parent);
                 parent = parent.getParent()) {
                if (levels.contains(parent)) {
                    depth++;
                }
            }
            max = Math.max(max, depth);
        }
        return max;
    }

    // The elements of the code of a method row that `counted` accepts
    private static Set<PsiElement> collect(KotlinCode code, Predicate<PsiElement> counted) {
        final Set<PsiElement> found = new HashSet<>();
        code.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (code.skips(element)) {
                    return;
                }
                if (counted.test(element)) {
                    found.add(element);
                }
                super.visitElement(element);
            }
        });
        return found;
    }

    // The elements under the roots that `counted` accepts, not entering those that `skip` accepts
    private static int count(List<? extends PsiElement> roots, Predicate<PsiElement> counted,
                             Predicate<PsiElement> skip) {
        final int[] count = {0};
        for (final PsiElement root : roots) {
            root.accept(new PsiRecursiveElementWalkingVisitor() {
                @Override
                public void visitElement(@NotNull PsiElement element) {
                    if (element != root && skip.test(element)) {
                        return;
                    }
                    if (counted.test(element)) {
                        count[0]++;
                    }
                    super.visitElement(element);
                }
            });
        }
        return count[0];
    }

    // The elements of the code of the class that `counted` accepts: not those of its nested classes with a row
    private static int ownCount(KtClassOrObject aClass, Set<KtClassOrObject> rows, Predicate<PsiElement> counted) {
        return count(List.of(aClass), counted,
                element -> element instanceof KtClassOrObject nested && rows.contains(nested));
    }

    // The elements of the code of the file class that `counted` accepts: its top-level functions and properties
    private static int fileClassCount(KtFile file, Predicate<PsiElement> counted) {
        return count(KotlinCode.ofFileClass(file).roots(), counted, element -> false);
    }

    /// A measure of the class rows of the class metrics: the elements of the code of the class that `counted` accepts.
    private static LanguageMeasure classCodeMeasure(Predicate<PsiElement> counted) {
        return (file, context, out) -> {
            final KotlinComputations.FileRows rows = KotlinComputations.FileRows.of(file, context);
            final Map<KtClassOrObject, String> classes = rows.classes();
            for (final Map.Entry<KtClassOrObject, String> row : classes.entrySet()) {
                if (KotlinComputations.isMeasuredClass(row.getKey())) {
                    out.value(row.getValue(), row.getKey(), ownCount(row.getKey(), classes.keySet(), counted));
                }
            }
            final String fileClass = rows.fileClass();
            if (fileClass != null) {
                out.value(fileClass, file, fileClassCount((KtFile) file, counted));
            }
        };
    }

    /// `class.suspend-functions` and `interface.suspend-functions`: the `suspend` functions among the method rows of
    /// each class row that `measured` accepts and, for the classes, of the file class row.
    private static LanguageMeasure suspendFunctionsMeasure(Predicate<KtClassOrObject> measured, boolean fileClass) {
        final LanguageMeasure classes = KotlinComputations.classMeasure(measured,
                aClass -> suspendFunctions(KotlinRows.methodsOf(aClass)));
        return (file, context, out) -> {
            classes.measure(file, context, out);
            final String key = fileClass ? KotlinComputations.FileRows.of(file, context).fileClass() : null;
            if (key != null) {
                out.value(key, file, suspendFunctions(KotlinRows.fileClassMethodsOf((KtFile) file)));
            }
        };
    }

    /// `method.not-null-assertion-density`: the `!!` of every method row that is not abstract over its non-comment
    /// lines of code (`method.ncloc`); 0 without such lines.
    private static LanguageMeasure methodDensityMeasure() {
        return (file, context, out) -> {
            for (final Map.Entry<KtDeclaration, String> row : KotlinComputations.FileRows.of(file, context).methods()
                    .entrySet()) {
                final KtDeclaration method = row.getKey();
                if (KotlinComputations.isAbstract(method)) {
                    continue;
                }
                final KotlinCode code = KotlinCode.of(method);
                final int lines = code.lines() - code.commentOnlyLines();
                if (lines == 0) {
                    out.value(row.getValue(), method, 0);
                } else {
                    out.ratio(row.getValue(), method, notNullAssertions(method), lines);
                }
            }
        };
    }

    /// `class.not-null-assertion-density`: the `!!` of the code of the class over its non-comment lines of code
    /// (`class.ncloc`); 0 without such lines.
    private static LanguageMeasure classDensityMeasure() {
        return (file, context, out) -> {
            final KotlinComputations.FileRows rows = KotlinComputations.FileRows.of(file, context);
            final Map<KtClassOrObject, String> classes = rows.classes();
            for (final Map.Entry<KtClassOrObject, String> row : classes.entrySet()) {
                final KtClassOrObject aClass = row.getKey();
                if (!KotlinComputations.isMeasuredClass(aClass)) {
                    continue;
                }
                final double lines = KotlinComputations.sourceLinesWithoutInnerClasses(aClass);
                if (lines == 0) {
                    out.value(row.getValue(), aClass, 0);
                } else {
                    out.ratio(row.getValue(), aClass,
                            ownCount(aClass, classes.keySet(), KotlinIdioms::isNotNullAssertion), lines);
                }
            }
            final String fileClass = rows.fileClass();
            if (fileClass != null) {
                final KotlinCode code = KotlinCode.ofFileClass((KtFile) file);
                final int lines = code.lines() - code.commentOnlyLines();
                if (lines == 0) {
                    out.value(fileClass, file, 0);
                } else {
                    out.ratio(fileClass, file, fileClassCount((KtFile) file, KotlinIdioms::isNotNullAssertion), lines);
                }
            }
        };
    }

    /// `class.extensions-received` and `interface.extensions-received` of the Kotlin rows: what the extension
    /// receivers of the run ([KotlinExtensionReceivers]) count for the class.
    private static LanguageMeasure extensionsReceivedMeasure(Predicate<KtClassOrObject> measured) {
        return (file, context, out) -> {
            final KotlinExtensionReceivers receivers = context.get(KotlinExtensionReceivers.INPUT);
            for (final Map.Entry<KtClassOrObject, String> row : KotlinComputations.FileRows.of(file, context)
                    .classes().entrySet()) {
                if (measured.test(row.getKey())) {
                    out.value(row.getValue(), row.getKey(), receivers.extensionsOf(row.getKey()));
                }
            }
        };
    }
}
