package stau.metro.metrics.kotlin;

import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.name.FqName;
import org.jetbrains.kotlin.psi.KtAnnotatedExpression;
import org.jetbrains.kotlin.psi.KtAnonymousInitializer;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS;
import org.jetbrains.kotlin.psi.KtBlockExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtCatchClause;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtContainerNodeForControlStructureBody;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtFinallySection;
import org.jetbrains.kotlin.psi.KtFunctionLiteral;
import org.jetbrains.kotlin.psi.KtIfExpression;
import org.jetbrains.kotlin.psi.KtLabeledExpression;
import org.jetbrains.kotlin.psi.KtLoopExpression;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtObjectDeclaration;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtParenthesizedExpression;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import org.jetbrains.kotlin.psi.KtPsiUtil;
import org.jetbrains.kotlin.psi.KtQualifiedExpression;
import org.jetbrains.kotlin.psi.KtSecondaryConstructor;
import org.jetbrains.kotlin.psi.KtTryExpression;
import org.jetbrains.kotlin.psi.KtTypeReference;
import org.jetbrains.kotlin.psi.KtWhenEntry;
import org.jetbrains.kotlin.psi.KtWhenExpression;
import stau.metro.core.LanguageMeasure;
import stau.metro.core.RowContribution;
import stau.metro.core.RunContext;
import stau.metro.core.RunInput;
import stau.metro.metrics.psi.FileInProgress;
import stau.metro.metrics.psi.TestSources;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/// The Kotlin coroutine risk metrics ([KotlinMetrics#COROUTINE_RISKS]): the calls on `GlobalScope`, the calls of
/// `runBlocking` in production code and the calls of `async` whose `Deferred` the function leaves unawaited. Their
/// definitions are those of the plan (`docs/plans/2026-12-12-kotlin-coroutine-metrics.md`) and of the help.
///
/// Whether a call counts depends only on the call and the code around it, so every level counts the same calls
/// ([FileRisks]) over its own code: a method row its [KotlinCode], a class row the code of the class without its
/// nested classes with a row, the file class row the top-level code, and a package, module or project every call of
/// its Kotlin files. The tree tells the candidates, calls whose callee is one of a few simple names, and only those are
/// resolved ([KotlinTargets]), so that a function of the project with the same name does not count; the walks use no
/// recursion.
final class KotlinCoroutines {

    /// What a call can risk; a call on `GlobalScope` of `async` whose value is discarded risks two.
    enum Risk { GLOBAL_SCOPE, RUN_BLOCKING, ASYNC_WITHOUT_AWAIT }

    private static final String COROUTINES = "kotlinx.coroutines";
    private static final String CHANNELS = "kotlinx.coroutines.channels";
    private static final String GLOBAL_SCOPE = "kotlinx.coroutines.GlobalScope";
    private static final String LAUNCH = "launch";
    private static final String ASYNC = "async";
    private static final String PRODUCE = "produce";
    private static final String RUN_BLOCKING = "runBlocking";
    // the simple names of the callees that may be one of the functions above, besides the aliases that the imports
    // of the file give them; no other call is resolved
    private static final Set<String> CANDIDATES = Set.of(LAUNCH, ASYNC, PRODUCE, RUN_BLOCKING);
    // the members of Job and Deferred that a Deferred (the call of async, or a variable that holds it) may be the
    // receiver of without its result being awaited nor handed on: they cancel, start or wait for the coroutine, or ask
    // its state, but leave its value and its exception in the Deferred
    private static final Set<String> NOT_CONSUMING = Set.of("cancel", "join", "start", "cancelAndJoin",
            "invokeOnCompletion", "isActive", "isCompleted", "isCancelled");

    private KotlinCoroutines() {
    }

    private static final Map<String, Supplier<LanguageMeasure>> MEASURES = Map.ofEntries(
            Map.entry(KotlinMetrics.METHOD_GLOBAL_SCOPE_USES.getId(), () -> methodMeasure(Risk.GLOBAL_SCOPE)),
            Map.entry(KotlinMetrics.METHOD_RUN_BLOCKING_CALLS.getId(), () -> methodMeasure(Risk.RUN_BLOCKING)),
            Map.entry(KotlinMetrics.METHOD_ASYNC_WITHOUT_AWAIT.getId(),
                    () -> methodMeasure(Risk.ASYNC_WITHOUT_AWAIT)),
            Map.entry(KotlinMetrics.CLASS_GLOBAL_SCOPE_USES.getId(), () -> classMeasure(Risk.GLOBAL_SCOPE)),
            Map.entry(KotlinMetrics.CLASS_RUN_BLOCKING_CALLS.getId(), () -> classMeasure(Risk.RUN_BLOCKING)),
            Map.entry(KotlinMetrics.CLASS_ASYNC_WITHOUT_AWAIT.getId(), () -> classMeasure(Risk.ASYNC_WITHOUT_AWAIT)));

    /// A new computation of a coroutine risk metric for one run, or `null` if the metric is not one of the method or
    /// class coroutine risk metrics.
    static @Nullable LanguageMeasure measure(@NotNull String metricId) {
        final Supplier<LanguageMeasure> measure = MEASURES.get(metricId);
        return measure == null ? null : measure.get();
    }

    /// `package.global-scope-uses`, `module.global-scope-uses` and `project.global-scope-uses`.
    static final RowContribution GLOBAL_SCOPE_USES = contribution(Risk.GLOBAL_SCOPE);

    /// `package.run-blocking-calls`, `module.run-blocking-calls` and `project.run-blocking-calls`.
    static final RowContribution RUN_BLOCKING_CALLS = contribution(Risk.RUN_BLOCKING);

    /// `package.async-without-await`, `module.async-without-await` and `project.async-without-await`.
    static final RowContribution ASYNC_WITHOUT_AWAIT = contribution(Risk.ASYNC_WITHOUT_AWAIT);

    /// The calls of the file that risk each [Risk], found in one walk of the file, in which only the candidates are
    /// resolved.
    static @NotNull Map<Risk, Set<KtCallExpression>> risksOf(@NotNull KtFile file) {
        final Map<Risk, Set<KtCallExpression>> risks = new EnumMap<>(Risk.class);
        for (final Risk risk : Risk.values()) {
            risks.put(risk, new HashSet<>());
        }
        final Map<String, Set<String>> names = candidateNames(file);
        file.accept(new PsiRecursiveElementWalkingVisitor() {
            private @Nullable Boolean test = null;

            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof KtCallExpression call
                        && call.getCalleeExpression() instanceof KtNameReferenceExpression callee
                        && names.containsKey(callee.getReferencedName())) {
                    countIfRisky(call, callee, names.get(callee.getReferencedName()));
                }
                super.visitElement(element);
            }

            // the call of a name that may be several functions (an alias of an import can reuse the name of another
            // candidate): the callee is resolved once, at the first function that the tree and the index do not rule
            // out, and the call is that of the first function the target is
            private void countIfRisky(KtCallExpression call, KtNameReferenceExpression callee, Set<String> functions) {
                List<PsiElement> targets = null;
                for (final String name : functions) {
                    // the tree and the index rule a call of runBlocking out before it is resolved
                    if (name.equals(RUN_BLOCKING) && (inMain(call) || isTest())) {
                        continue;
                    }
                    if (targets == null) {
                        targets = KotlinTargets.of(callee);
                    }
                    if (!isFunction(targets, name.equals(PRODUCE) ? CHANNELS : COROUTINES, name)) {
                        continue;
                    }
                    if (name.equals(RUN_BLOCKING)) {
                        risks.get(Risk.RUN_BLOCKING).add(call);
                    } else {
                        if (hasGlobalScopeReceiver(call)) {
                            risks.get(Risk.GLOBAL_SCOPE).add(call);
                        }
                        if (name.equals(ASYNC) && isUnawaited(call)) {
                            risks.get(Risk.ASYNC_WITHOUT_AWAIT).add(call);
                        }
                    }
                    return;
                }
            }

            // whether the file is under a test source root, asked once
            private boolean isTest() {
                if (test == null) {
                    test = TestSources.isTest(file);
                }
                return test;
            }
        });
        return risks;
    }

    /// The simple names of the callees that may be one of the functions of the risks, each with the names of the
    /// functions it may be, in a stable order: the name itself, if it is one of them, and the functions that the
    /// imports of the file give an alias of that name (`import kotlinx.coroutines.async as go`, [KotlinImports]).
    /// An alias may reuse the name of another function (`import kotlinx.coroutines.async as launch`), so a name can
    /// be several functions, and the call tells which by what it resolves to.
    private static Map<String, Set<String>> candidateNames(KtFile file) {
        final Map<String, Set<String>> names = new HashMap<>();
        for (final String name : CANDIDATES) {
            names.computeIfAbsent(name, k -> new LinkedHashSet<>()).add(name);
        }
        KotlinImports.aliases(file).forEach((alias, functions) -> {
            for (final String name : functions) {
                if (CANDIDATES.contains(name)) {
                    names.computeIfAbsent(alias, k -> new LinkedHashSet<>()).add(name);
                }
            }
        });
        return names;
    }

    /// Whether one of the targets is the function `name` of `owner`, a package for a top-level function or a class
    /// for a member: a Kotlin declaration (of the sources or of a decompiled library) by its qualified name, or a
    /// method that Java sees, of the class `owner` or of a class of the package `owner` (`BuildersKt.launch`).
    static boolean isFunction(@NotNull List<PsiElement> targets, @NotNull String owner, @NotNull String name) {
        for (final PsiElement target : targets) {
            if (target instanceof KtNamedFunction function) {
                final FqName fqName = function.getFqName();
                if (fqName != null && fqName.asString().equals(owner + '.' + name)) {
                    return true;
                }
            } else if (target instanceof PsiMethod method && method.getName().equals(name)) {
                final PsiClass aClass = method.getContainingClass();
                final String qualifiedName = aClass == null ? null : aClass.getQualifiedName();
                if (qualifiedName != null && (qualifiedName.equals(owner)
                        || StringUtil.getPackageName(qualifiedName).equals(owner))) {
                    return true;
                }
            }
        }
        return false;
    }

    /// Whether the call is the selector of a qualified expression whose receiver is written as a name, simple or
    /// qualified, in parentheses or not, that resolves to the object `kotlinx.coroutines.GlobalScope`:
    /// `GlobalScope.launch { }`. An implicit receiver (`with(GlobalScope) { launch { } }`) or a variable is not.
    private static boolean hasGlobalScopeReceiver(KtCallExpression call) {
        if (!(call.getParent() instanceof KtQualifiedExpression qualified) || qualified.getSelectorExpression() != call) {
            return false;
        }
        KtExpression receiver = KtPsiUtil.safeDeparenthesize(qualified.getReceiverExpression());
        if (receiver instanceof KtQualifiedExpression qualifiedReceiver) {
            receiver = qualifiedReceiver.getSelectorExpression();
        }
        if (!(receiver instanceof KtNameReferenceExpression name)) {
            return false;
        }
        for (final PsiElement target : KotlinTargets.of(name)) {
            if (target instanceof KtObjectDeclaration object && object.getFqName() != null
                    && object.getFqName().asString().equals(GLOBAL_SCOPE)
                    || target instanceof PsiClass aClass && GLOBAL_SCOPE.equals(aClass.getQualifiedName())) {
                return true;
            }
        }
        return false;
    }

    /// Whether the element lies inside a top-level `main` function, the entry point of a program, where blocking
    /// the thread is what `runBlocking` is for.
    private static boolean inMain(PsiElement element) {
        for (PsiElement parent = element.getParent(); parent != null && !(parent instanceof PsiFile);
             parent = parent.getParent()) {
            if (parent instanceof KtNamedFunction function && isMain(function)) {
                return true;
            }
        }
        return false;
    }

    /// Whether the function is a top-level `main`: `fun main()` or `fun main(args: Array<String>)` (also `vararg
    /// args: String`), `suspend` or not, without a receiver nor type parameters.
    static boolean isMain(@NotNull KtNamedFunction function) {
        if (!function.isTopLevel() || !"main".equals(function.getName())
                || function.getReceiverTypeReference() != null || !function.getTypeParameters().isEmpty()) {
            return false;
        }
        final List<KtParameter> parameters = function.getValueParameters();
        if (parameters.isEmpty()) {
            return true;
        }
        if (parameters.size() > 1) {
            return false;
        }
        final KtParameter parameter = parameters.getFirst();
        final String type = typeText(parameter.getTypeReference());
        return parameter.isVarArg() ? type.equals("String") : type.equals("Array<String>")
                || type.equals("Array<outString>");
    }

    // The text of the type without white space nor the package `kotlin.` (`kotlin.Array<kotlin.String>`)
    private static String typeText(@Nullable KtTypeReference type) {
        return type == null ? "" : type.getText().replaceAll("\\s", "").replace("kotlin.", "");
    }

    /// Whether the `Deferred` of a call of `async` is left unawaited by the function, as far as the function shows it:
    /// it is kept in a local variable that the function never awaits nor hands on ([#isAwaitedOrHandedOn]), or nobody
    /// takes its value. That is the case of the receiver of a member that leaves its result in it ([#leavesTheResult]:
    /// `async { }.join()`); of a statement of a block that is not the last one; of the last statement of the block body
    /// of a function, an accessor, a secondary constructor, an `init` block, a loop or a `finally`; of the last
    /// statement of a lambda whose return type is `Unit` ([KotlinTypes#returnsUnit(KtFunctionLiteral)], asked only
    /// here); and of the body of a loop without braces.
    ///
    /// What gives its value to a larger expression follows the same rules with that expression, so the walk climbs from
    /// one to the other without recursion: the last value of a branch of an `if`, a `when`, a `try` or a `catch`, an
    /// operand of `?:`, and what a cast, parentheses, an annotation or a label wrap ([#wrapped]). A value that goes
    /// anywhere else (chained with a call that takes it, returned, passed as an argument, stored in a property, the
    /// value of a lambda that does not return `Unit`) is not followed.
    private static boolean isUnawaited(KtCallExpression call) {
        KtExpression value = call;
        if (call.getParent() instanceof KtQualifiedExpression qualified && qualified.getSelectorExpression() == call) {
            value = qualified;
        }
        while (true) {
            value = wrapped(value);
            if (leavesTheResult(value)) {
                return true;
            }
            final PsiElement parent = value.getParent();
            if (parent instanceof KtProperty property && property.isLocal() && property.getInitializer() == value) {
                return !isAwaitedOrHandedOn(property);
            }
            final PsiElement owner;
            if (parent instanceof KtBlockExpression block) {
                final List<KtExpression> statements = block.getStatements();
                if (statements.isEmpty() || statements.getLast() != value) {
                    return true;
                }
                owner = block.getParent();
                if (owner instanceof KtFunctionLiteral lambda) {
                    return KotlinTypes.returnsUnit(lambda);
                }
                if (owner instanceof KtNamedFunction || owner instanceof KtPropertyAccessor
                        || owner instanceof KtSecondaryConstructor || owner instanceof KtAnonymousInitializer
                        || owner instanceof KtFinallySection) {
                    return true;
                }
            } else {
                // a branch without braces, or an operand
                owner = parent;
            }
            if (owner instanceof KtContainerNodeForControlStructureBody body
                    && body.getParent() instanceof KtLoopExpression) {
                return true;
            }
            value = branched(owner, parent instanceof KtBlockExpression);
            if (value == null) {
                return false;
            }
        }
    }

    // The `if`, `when`, `try` or `?:` that has the value of a branch of `owner`, with braces or not; `null` if there is
    // none. A method with a return for each, not a variable that takes one or another: the class that they all extend
    // in 2026.2 is not the one they do in 2026.3, which would not load the compiled method (./gradlew verifyClasses)
    private static @Nullable KtExpression branched(PsiElement owner, boolean braces) {
        if (owner instanceof KtContainerNodeForControlStructureBody body
                && body.getParent() instanceof KtIfExpression ifExpression) {
            return ifExpression;
        }
        if (owner instanceof KtWhenEntry entry && entry.getParent() instanceof KtWhenExpression when) {
            return when;
        }
        if (braces && owner instanceof KtTryExpression tryExpression) {
            return tryExpression;
        }
        if (owner instanceof KtCatchClause clause && clause.getParent() instanceof KtTryExpression tryExpression) {
            return tryExpression;
        }
        if (owner instanceof KtBinaryExpression elvis && KotlinCyclomaticComplexity.isElvis(elvis)) {
            return elvis;
        }
        return null;
    }

    // The expression with what is around it and has its value: parentheses, an annotation, a label or a cast
    private static KtExpression wrapped(KtExpression expression) {
        KtExpression value = expression;
        while (value.getParent() instanceof KtParenthesizedExpression
                || value.getParent() instanceof KtAnnotatedExpression
                || value.getParent() instanceof KtLabeledExpression
                || value.getParent() instanceof KtBinaryExpressionWithTypeRHS) {
            value = (KtExpression) value.getParent();
        }
        return value;
    }

    /// Whether a reference to the local variable, in the block that declares it, awaits its `Deferred` or hands it on
    /// ([#handles]): `d.await()`, `return d`, `awaitAll(d)`, `d.let { }`... The references are found in the tree, not
    /// resolved ([KotlinExpressions.Constants#localDeclarationOf]), so one inside a local or anonymous class, where
    /// that lookup stops, is not seen.
    private static boolean isAwaitedOrHandedOn(KtProperty variable) {
        final String name = variable.getName();
        final PsiElement scope = variable.getParent();
        if (name == null || scope == null) {
            return true;
        }
        final boolean[] handled = {false};
        scope.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof KtNameReferenceExpression reference
                        && name.equals(reference.getReferencedName()) && !isSelector(reference)
                        && KotlinExpressions.Constants.localDeclarationOf(reference) == variable
                        && handles(reference)) {
                    handled[0] = true;
                    stopWalking();
                    return;
                }
                super.visitElement(element);
            }
        });
        return handled[0];
    }

    // Whether the name is the selector of a qualified expression (`other.d`), which names a member and not a local
    private static boolean isSelector(KtNameReferenceExpression name) {
        return name.getParent() instanceof KtQualifiedExpression qualified && qualified.getSelectorExpression() == name;
    }

    // Whether the reference to the variable that holds the Deferred awaits it or hands it on: any use but the target
    // of an assignment or the receiver of a member that does not consume the result ([#leavesTheResult]); as a
    // receiver of anything else (`await()`, `let`, `also`, `onAwait`) the Deferred goes where the metric does not
    // follow it
    private static boolean handles(KtNameReferenceExpression reference) {
        final KtExpression value = wrapped(reference);
        return !leavesTheResult(value)
                && !(value.getParent() instanceof KtBinaryExpression assignment
                && assignment.getOperationToken() == KtTokens.EQ && assignment.getLeft() == value);
    }

    // Whether the expression, a Deferred, is the receiver of a member that does not consume its result
    // ([#NOT_CONSUMING]): `d.cancel()`, `async { }.join()`
    private static boolean leavesTheResult(KtExpression deferred) {
        if (!(deferred.getParent() instanceof KtQualifiedExpression qualified)
                || qualified.getReceiverExpression() != deferred) {
            return false;
        }
        final KtExpression selector = qualified.getSelectorExpression();
        final KtExpression name = selector instanceof KtCallExpression call ? call.getCalleeExpression() : selector;
        return name instanceof KtNameReferenceExpression member && NOT_CONSUMING.contains(member.getReferencedName());
    }

    /// A measure of the method rows that are not abstract: the calls of the risk in the code of each.
    private static LanguageMeasure methodMeasure(Risk risk) {
        return (file, context, out) -> {
            final Set<KtCallExpression> calls = FileRisks.of(file, context).calls(risk);
            for (final Map.Entry<KtDeclaration, String> row : KotlinComputations.FileRows.of(file, context).methods()
                    .entrySet()) {
                if (!KotlinComputations.isAbstract(row.getKey())) {
                    out.value(row.getValue(), row.getKey(),
                            calls.isEmpty() ? 0 : countIn(KotlinCode.of(row.getKey()), calls));
                }
            }
        };
    }

    // The calls inside the code of a method row
    private static int countIn(KotlinCode code, Set<KtCallExpression> calls) {
        final int[] count = {0};
        code.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (code.skips(element)) {
                    return;
                }
                if (element instanceof KtCallExpression call && calls.contains(call)) {
                    count[0]++;
                }
                super.visitElement(element);
            }
        });
        return count[0];
    }

    /// A measure of the class rows that are classes and of the file class row: the calls of the risk in the code of
    /// each. A call belongs to the innermost class with a row that holds it, or to the file class when none does.
    private static LanguageMeasure classMeasure(Risk risk) {
        return (file, context, out) -> {
            final KotlinComputations.FileRows rows = KotlinComputations.FileRows.of(file, context);
            final Map<KtClassOrObject, String> classes = rows.classes();
            final Map<PsiElement, Integer> counts = new HashMap<>();
            for (final KtCallExpression call : FileRisks.of(file, context).calls(risk)) {
                counts.merge(ownerOf(call, classes.keySet(), file), 1, Integer::sum);
            }
            for (final Map.Entry<KtClassOrObject, String> row : classes.entrySet()) {
                if (KotlinComputations.isMeasuredClass(row.getKey())) {
                    out.value(row.getValue(), row.getKey(), counts.getOrDefault(row.getKey(), 0));
                }
            }
            final String fileClass = rows.fileClass();
            if (fileClass != null) {
                out.value(fileClass, file, counts.getOrDefault(file, 0));
            }
        };
    }

    // The innermost class row that holds the call, or the file when none does
    private static PsiElement ownerOf(KtCallExpression call, Set<KtClassOrObject> rows, PsiFile file) {
        for (PsiElement parent = call.getParent(); parent != null && parent != file; parent = parent.getParent()) {
            if (parent instanceof KtClassOrObject aClass && rows.contains(aClass)) {
                return aClass;
            }
        }
        return file;
    }

    /// The contribution of a Kotlin file to the package, module and project metrics of the risk: a row, and the calls
    /// of the risk in the whole file.
    private static RowContribution contribution(Risk risk) {
        return (file, context, tally) -> {
            tally.addRows(file);
            final int calls = FileRisks.of(file, context).calls(risk).size();
            if (calls > 0) {
                tally.add(file, calls);
            }
        };
    }

    /// The calls of the file in progress that risk each [Risk] ([#risksOf]), found once per file and run for every
    /// level of the three metrics. Only the file in progress is kept, as `KotlinComputations.FileUses` does.
    static final class FileRisks {

        static final RunInput<FileRisks> INPUT = RunInput.of("KotlinFileCoroutineRisks", context -> new FileRisks());

        private final FileInProgress inProgress = new FileInProgress();
        private @Nullable KtFile file = null;
        private @Nullable Map<Risk, Set<KtCallExpression>> risks = null;

        private FileRisks() {
        }

        /// The risks of the file, from the context of the run.
        static @NotNull FileRisks of(@NotNull PsiFile file, @NotNull RunContext context) {
            final FileRisks risks = context.get(INPUT);
            if (risks.inProgress.enter(file)) {
                risks.file = (KtFile) file;
                risks.risks = null;
            }
            return risks;
        }

        /// The calls of the file that risk `risk`.
        @NotNull Set<KtCallExpression> calls(@NotNull Risk risk) {
            if (risks == null) {
                risks = risksOf(file);
            }
            return risks.get(risk);
        }
    }
}
