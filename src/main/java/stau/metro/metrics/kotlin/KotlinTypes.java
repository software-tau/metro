package stau.metro.metrics.kotlin;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.analysis.api.session.AnalyzeKt;
import org.jetbrains.kotlin.analysis.api.types.KaClassType;
import org.jetbrains.kotlin.analysis.api.types.KaDefinitelyNotNullType;
import org.jetbrains.kotlin.analysis.api.types.KaFlexibleType;
import org.jetbrains.kotlin.analysis.api.types.KaType;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFunctionLiteral;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtWhenEntry;
import org.jetbrains.kotlin.psi.KtWhenExpression;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Predicate;

/// The only questions of types that the Kotlin metrics ask, through the Analysis API. Everything else is read from the
/// tree, or resolved by [KotlinTargets].
///
/// Never on the EDT: the Analysis API refuses it there and throws `ProhibitedAnalysisException`, an
/// `IllegalStateException`. A run of the plugin computes in a background thread; were it called on the EDT, the
/// exception would drop the metric for that file and mark the run partial, rather than give a wrong value.
final class KotlinTypes {

    private static final Logger LOG = Logger.getInstance(KotlinTypes.class);

    // the compiler's answer to whether a `when` is exhaustive; the tests replace it ([#replaceCompilerRule])
    private static volatile Predicate<KtWhenExpression> compilerRule = KotlinTypes::hasNoMissingCases;
    // set once the compiler's answer failed to link: from then on the rule of the cases answers
    private static final AtomicBoolean compilerRuleUnavailable = new AtomicBoolean();
    // the compiler's answer to the class of the subject of a `when`; the tests replace it ([#replaceSubjectRule])
    private static volatile Function<KtWhenExpression, PsiElement> subjectRule =
            KotlinTypes::compilerSubjectClass;
    // set once the compiler's answer to the subject failed to link: from then on the rule of the cases answers
    private static final AtomicBoolean subjectRuleUnavailable = new AtomicBoolean();

    private KotlinTypes() {
    }

    /// Whether the inferred return type of a function with an expression body and no written type is `Unit`; `false`
    /// when the type cannot be inferred (an error type is not `Unit`).
    static boolean returnsUnit(@NotNull KtNamedFunction function) {
        return AnalyzeKt.analyze(function, session -> session.isUnitType(session.getReturnType(function)));
    }

    /// Whether the inferred return type of the lambda is `Unit`, as for a lambda passed where a function that returns
    /// `Unit` is expected (`forEach { }`, `launch { }`), whose last expression then gives nobody its value; `false`
    /// when the type cannot be inferred.
    static boolean returnsUnit(@NotNull KtFunctionLiteral lambda) {
        return AnalyzeKt.analyze(lambda, session -> session.isUnitType(session.getReturnType(lambda)));
    }

    /// Whether the entries of the `when` cover every value of its subject, as the compiler sees it: a `when` over an
    /// `enum`, a sealed type or a `Boolean` with a branch for each, or one with an `else`; not a `when` over an `Int`
    /// or a `String` without `else`.
    ///
    /// The compiler's answer (`computeMissingCases`) is an API of the Kotlin plugin without a promise of
    /// compatibility. If a version of the plugin changes it so that the call no longer links (a `LinkageError` such
    /// as `NoSuchMethodError`), the failure is logged once and, for the rest of the session, the rule of the cases
    /// answers ([KotlinWhenCases#coverEveryValue]), which reads the tree and resolves the names of the entries.
    static boolean isExhaustive(@NotNull KtWhenExpression expression) {
        if (!compilerRuleUnavailable.get()) {
            try {
                return compilerRule.test(expression);
            } catch (LinkageError error) {
                if (compilerRuleUnavailable.compareAndSet(false, true)) {
                    LOG.warn("The Kotlin plugin does not answer whether a when is exhaustive as expected; "
                            + "Stau Metro decides it from the cases of the when from now on", error);
                }
            }
        }
        return KotlinWhenCases.coverEveryValue(expression);
    }

    /// Whether the `when` needs no `else`: it has a subject or a subject variable, has entries, has no `else`, and its
    /// entries cover every value ([#isExhaustive]). The compiler is asked only when the checks of the tree pass.
    static boolean isExhaustiveWithoutElse(@NotNull KtWhenExpression expression) {
        if (expression.getSubjectExpression() == null && expression.getSubjectVariable() == null
                || expression.getEntries().isEmpty()) {
            return false;
        }
        for (final KtWhenEntry entry : expression.getEntries()) {
            if (entry.isElse()) {
                return false;
            }
        }
        return isExhaustive(expression);
    }

    /// The class of the type of the subject of the `when`, as the compiler sees it: the declared type of the subject
    /// variable (`when (val s: Shape = f())`), or the type of the subject expression, smart casts included, through a
    /// type alias and nullable or not; the declaration of the class (a `KtClassOrObject` of the sources, or the
    /// navigation element of a `PsiClass`). `null` without a subject, or when the type is not a class type (a type
    /// parameter, an intersection) or cannot be inferred.
    ///
    /// As for [#isExhaustive], the compiler's answer is an API without a promise of compatibility: if the call no
    /// longer links, the failure is logged once and the rule of the cases answers for the rest of the session
    /// ([KotlinWhenCases#subjectClass]).
    static @Nullable PsiElement subjectClass(@NotNull KtWhenExpression expression) {
        if (!subjectRuleUnavailable.get()) {
            try {
                return subjectRule.apply(expression);
            } catch (LinkageError error) {
                if (subjectRuleUnavailable.compareAndSet(false, true)) {
                    LOG.warn("The Kotlin plugin does not answer the type of the subject of a when as expected; "
                            + "Stau Metro decides it from the written types and the cases of the when from now on",
                            error);
                }
            }
        }
        return KotlinWhenCases.subjectClass(expression);
    }

    private static @Nullable PsiElement compilerSubjectClass(KtWhenExpression expression) {
        final KtProperty variable = expression.getSubjectVariable();
        final KtExpression subject = variable != null ? null : expression.getSubjectExpression();
        if (variable == null && subject == null) {
            return null;
        }
        return AnalyzeKt.analyze(expression, session -> {
            KaType type = variable != null ? session.getReturnType(variable) : session.getExpressionType(subject);
            // a platform type of Java (`Kind!`) is its lower bound, `T & Any` the type it is made of
            while (type instanceof KaFlexibleType || type instanceof KaDefinitelyNotNullType) {
                type = type instanceof KaFlexibleType flexible ? flexible.getLowerBound()
                        : ((KaDefinitelyNotNullType) type).getOriginal();
            }
            if (!(type instanceof KaClassType classType)) {
                return null;
            }
            final PsiElement declaration = classType.getSymbol().getPsi();
            return declaration == null ? null : declaration.getNavigationElement();
        });
    }

    private static boolean hasNoMissingCases(KtWhenExpression expression) {
        return AnalyzeKt.analyze(expression, session -> session.computeMissingCases(expression).isEmpty());
    }

    /// For the tests: answers whether a `when` is exhaustive with `rule` in place of the compiler's answer, as if
    /// that had never failed, until the returned action runs, which puts both back.
    static @NotNull Runnable replaceCompilerRule(@NotNull Predicate<KtWhenExpression> rule) {
        final Predicate<KtWhenExpression> saved = compilerRule;
        final boolean savedUnavailable = compilerRuleUnavailable.getAndSet(false);
        compilerRule = rule;
        return () -> {
            compilerRule = saved;
            compilerRuleUnavailable.set(savedUnavailable);
        };
    }

    /// For the tests: gives the class of the subject of a `when` with `rule` in place of the compiler's answer, as if
    /// that had never failed, until the returned action runs, which puts both back.
    static @NotNull Runnable replaceSubjectRule(@NotNull Function<KtWhenExpression, PsiElement> rule) {
        final Function<KtWhenExpression, PsiElement> saved = subjectRule;
        final boolean savedUnavailable = subjectRuleUnavailable.getAndSet(false);
        subjectRule = rule;
        return () -> {
            subjectRule = saved;
            subjectRuleUnavailable.set(savedUnavailable);
        };
    }
}
