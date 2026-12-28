package stau.metro.metrics.kotlin;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiReference;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.analysis.api.components.KaSubtypingErrorTypePolicy;
import org.jetbrains.kotlin.analysis.api.session.AnalyzeKt;
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol;
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol;
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbol;
import org.jetbrains.kotlin.analysis.api.symbols.KaVariableSymbol;
import org.jetbrains.kotlin.analysis.api.types.KaClassType;
import org.jetbrains.kotlin.analysis.api.types.KaDefinitelyNotNullType;
import org.jetbrains.kotlin.analysis.api.types.KaFlexibleType;
import org.jetbrains.kotlin.analysis.api.types.KaType;
import org.jetbrains.kotlin.idea.references.KtReference;
import org.jetbrains.kotlin.name.ClassId;
import org.jetbrains.kotlin.name.FqName;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtElement;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFunctionLiteral;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtTypeReference;
import org.jetbrains.kotlin.psi.KtWhenEntry;
import org.jetbrains.kotlin.psi.KtWhenExpression;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/// The only questions of types, and of the implicit receiver of a name, that the Kotlin metrics ask, through the
/// Analysis API. Everything else is read from the tree, or resolved by [KotlinTargets].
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
    // set once a question of KotlinCallees failed to link: from then on none is asked
    private static final AtomicBoolean calleesUnavailable = new AtomicBoolean();
    // the compiler's answer to whether a name takes the receiver of an extension; the tests replace it
    // ([#replaceReceiverRule]). A lambda, so that KotlinReceivers is linked when it is asked, inside the `try`
    private static volatile BiFunction<KtNameReferenceExpression, KtTypeReference, Boolean> receiverRule =
            (name, extension) -> KotlinReceivers.takesTheReceiverOf(name, extension);
    // set once the compiler's answer to the receiver failed to link: from then on it does not tell
    private static final AtomicBoolean receiverRuleUnavailable = new AtomicBoolean();
    // set once the compiler's answer to the type of an exception failed to link: from then on nothing is one
    private static final AtomicBoolean exceptionRuleUnavailable = new AtomicBoolean();
    private static final ClassId THROWABLE = ClassId.topLevel(new FqName("kotlin.Throwable"));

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

    /// Whether the call never returns: its type is `Nothing` (`error("x")`, `TODO()`, `exitProcess(1)`, a function of
    /// the project declared so); `false` for `Nothing?` and when the type cannot be inferred.
    static boolean neverReturns(@NotNull KtExpression call) {
        return AnalyzeKt.analyze(call, session -> {
            final KaType type = session.getExpressionType(call);
            return type != null && session.isNothingType(type) && !session.isMarkedNullable(type);
        });
    }

    /// Whether the type of the expression, nullable or not, is that of an exception; `false` when it cannot be inferred.
    ///
    /// If the call to the compiler no longer links, as for [#isExhaustive], the failure is logged once and the answer is
    /// `false` for the rest of the session.
    static boolean isException(@NotNull KtExpression expression) {
        if (!exceptionRuleUnavailable.get()) {
            try {
                return compilerIsException(expression);
            } catch (LinkageError error) {
                if (exceptionRuleUnavailable.compareAndSet(false, true)) {
                    LOG.warn("The Kotlin plugin does not answer whether a type is that of an exception as expected; "
                            + "Stau Metro takes none as one from now on", error);
                }
            }
        }
        return false;
    }

    private static boolean compilerIsException(KtExpression expression) {
        return AnalyzeKt.analyze(expression, session -> {
            final KaType type = session.getExpressionType(expression);
            return type != null && session.isSubtypeOf(type, THROWABLE, KaSubtypingErrorTypePolicy.STRICT);
        });
    }

    /// The declarations of the classes and interfaces that the class or the object expression extends, directly or not,
    /// each once: a `KtClassOrObject` or a `PsiClass`. Those of a type that does not resolve are left out.
    static @NotNull Set<PsiElement> superclasses(@NotNull KtClassOrObject aClass) {
        return AnalyzeKt.analyze(aClass, session -> {
            final Set<PsiElement> declarations = new LinkedHashSet<>();
            final KaClassSymbol symbol = session.getClassSymbol(aClass);
            for (final KaType direct : symbol == null ? List.<KaType>of() : symbol.getSuperTypes()) {
                addClass(direct, declarations);
                session.getAllSupertypes(direct).iterator().forEachRemaining(type -> addClass(type, declarations));
            }
            return declarations;
        });
    }

    /// The declarations that the references of the element resolve to when it is a member that a type takes from
    /// another and has no declaration of its own, as the `invoke` of a type that extends a function type
    /// (`interface Lazily<T> : () -> T`) or of a reference to a function (`::f`): the member of the type that declares
    /// it. Empty if nothing resolves, and for a type without a declaration (a `suspend` function type).
    static @NotNull List<PsiElement> originals(@NotNull KtElement element) {
        return AnalyzeKt.analyze(element, session -> {
            final List<PsiElement> originals = new ArrayList<>();
            for (final PsiReference reference : element.getReferences()) {
                if (reference instanceof KtReference kotlin) {
                    for (final KaSymbol symbol : session.resolveToSymbols(kotlin)) {
                        final PsiElement declaration = symbol instanceof KaCallableSymbol callable
                                ? session.getFakeOverrideOriginal(callable).getPsi() : null;
                        if (declaration != null) {
                            originals.add(declaration);
                        }
                    }
                }
            }
            return originals;
        });
    }

    /// The constructor that a call written with the name of a type alias calls (`typealias Bar = Foo`, `Bar(1)`), or a
    /// reference to it (`::Bar`), of Kotlin or of Java, or the class if nobody wrote its constructor; `null` when the
    /// compiler does not tell.
    static @Nullable PsiElement aliasedConstructor(@NotNull KtElement call) {
        return answerOfCallees(() -> KotlinCallees.aliasedConstructor(call));
    }

    /// The function `set` that writes the element in the compound assignment or the increment of an element
    /// (`x[1] += 3`, `x[2]++`); `null` when there is none (an array, a `plusAssign` of the element) or the compiler
    /// does not tell.
    static @Nullable PsiElement compoundSetter(@NotNull KtExpression operation) {
        return answerOfCallees(() -> KotlinCallees.compoundSetter(operation));
    }

    // As for #isExhaustive, the compiler's answer is an API without a promise of compatibility: if a call no longer
    // links, the failure is logged once and the answer is `null` for the rest of the session
    private static @Nullable PsiElement answerOfCallees(Supplier<PsiElement> question) {
        if (!calleesUnavailable.get()) {
            try {
                return question.get();
            } catch (LinkageError error) {
                if (calleesUnavailable.compareAndSet(false, true)) {
                    LOG.warn("The Kotlin plugin does not answer what a call calls as expected; "
                            + "Stau Metro takes it from the names from now on", error);
                }
            }
        }
        return null;
    }

    private static void addClass(KaType type, Set<PsiElement> declarations) {
        final PsiElement declaration = type instanceof KaClassType classType ? classType.getSymbol().getPsi() : null;
        if (declaration != null) {
            declarations.add(declaration);
        }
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

    /// Whether the name, written without a receiver, takes the receiver of the extension whose receiver type is
    /// `extension` for its own, and not that of a lambda, of a local extension or of a class inside it; `null` when the
    /// compiler does not tell (code that does not compile).
    ///
    /// As for [#isExhaustive], the compiler's answer is an API without a promise of compatibility: if the call no
    /// longer links, the failure is logged once and the answer is `null` for the rest of the session.
    static @Nullable Boolean takesTheReceiverOf(@NotNull KtNameReferenceExpression name,
                                                @NotNull KtTypeReference extension) {
        if (!receiverRuleUnavailable.get()) {
            try {
                return receiverRule.apply(name, extension);
            } catch (LinkageError error) {
                if (receiverRuleUnavailable.compareAndSet(false, true)) {
                    LOG.warn("The Kotlin plugin does not answer which receiver a name takes as expected; "
                            + "Stau Metro decides it from the headers of the classes from now on", error);
                }
            }
        }
        return null;
    }

    /// Whether the name resolves to a variable or a property, even if [KotlinTargets#of] gives no declaration of it: a
    /// property that a class takes from two of its supertypes has none (`length` of a `StringBuilder`).
    static boolean isVariable(@NotNull KtNameReferenceExpression name) {
        return AnalyzeKt.analyze(name, session -> {
            for (final PsiReference reference : name.getReferences()) {
                if (reference instanceof KtReference kotlin
                        && session.resolveToSymbols(kotlin).stream().anyMatch(KaVariableSymbol.class::isInstance)) {
                    return true;
                }
            }
            return false;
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

    /// For the tests: answers whether a name takes the receiver of an extension with `rule` in place of the compiler's
    /// answer, as if that had never failed, until the returned action runs, which puts both back.
    static @NotNull Runnable replaceReceiverRule(
            @NotNull BiFunction<KtNameReferenceExpression, KtTypeReference, Boolean> rule) {
        final BiFunction<KtNameReferenceExpression, KtTypeReference, Boolean> saved = receiverRule;
        final boolean savedUnavailable = receiverRuleUnavailable.getAndSet(false);
        receiverRule = rule;
        return () -> {
            receiverRule = saved;
            receiverRuleUnavailable.set(savedUnavailable);
        };
    }
}
