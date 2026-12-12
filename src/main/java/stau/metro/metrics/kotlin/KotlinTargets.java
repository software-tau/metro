package stau.metro.metrics.kotlin;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiReference;
import com.intellij.psi.ResolveResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.idea.references.KtReference;
import org.jetbrains.kotlin.psi.KtArrayAccessExpression;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtConstructor;
import org.jetbrains.kotlin.psi.KtCollectionLiteralExpression;
import org.jetbrains.kotlin.psi.KtConstructorDelegationCall;
import org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry;
import org.jetbrains.kotlin.psi.KtForExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtObjectDeclaration;
import org.jetbrains.kotlin.psi.KtPropertyDelegate;
import org.jetbrains.kotlin.psi.KtReferenceExpression;
import org.jetbrains.kotlin.psi.KtSimpleNameExpression;
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry;
import org.jetbrains.kotlin.psi.KtValueArgument;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/// What the Kotlin references of an element resolve to. The only place of the plugin that resolves Kotlin: through
/// the PSI references of Kotlin (`KtReference` and `multiResolve`), never `resolve()`, which gives `null` when there
/// are several targets. The targets are declarations: of Kotlin (`KtNamedFunction`, `KtPrimaryConstructor`,
/// `KtClass`...), also those of compiled code, or of Java (`PsiMethod`, `PsiClass`...).
final class KotlinTargets {

    private KotlinTargets() {
    }

    /// Whether the element is of a kind that can have a Kotlin reference, so that asking `getReferences()` of any
    /// other is a waste (the literals, the keywords, the white space, the blocks, the type references, which hold
    /// their name as a [KtSimpleNameExpression] child). These are the kinds the Kotlin PSI reference providers answer
    /// for (`org.jetbrains.kotlin.psiReferenceProvider`): a name (simple, operator, label, constructor delegation),
    /// a call (its `invoke`), a `for` loop (`iterator`, `hasNext`, `next`), a property delegate (`getValue`...), a
    /// destructuring entry (`componentN`), an index access (`get`, `set`), a collection literal and an argument of
    /// an annotation (the default parameter `value`). KDoc names are not here: the KDoc is never walked.
    static boolean canHaveReferences(@NotNull PsiElement element) {
        return element instanceof KtReferenceExpression
                || element instanceof KtSimpleNameExpression
                || element instanceof KtCallExpression
                || element instanceof KtForExpression
                || element instanceof KtPropertyDelegate
                || element instanceof KtDestructuringDeclarationEntry
                || element instanceof KtArrayAccessExpression
                || element instanceof KtCollectionLiteralExpression
                || element instanceof KtValueArgument;
    }

    /// Every target of every `KtReference` of the element (`multiResolve(false)`), in order and without repeats;
    /// empty for an element without Kotlin references or whose references do not resolve. References of other
    /// languages (those of the text of a string literal) are left out.
    static @NotNull List<PsiElement> of(@NotNull PsiElement element) {
        ProgressManager.checkCanceled();
        final Set<PsiElement> targets = new LinkedHashSet<>();
        for (final PsiReference reference : element.getReferences()) {
            if (reference instanceof KtReference kotlin) {
                for (final ResolveResult result : kotlin.multiResolve(false)) {
                    if (result.getElement() != null) {
                        targets.add(result.getElement());
                    }
                }
            }
        }
        return new ArrayList<>(targets);
    }

    /// What a call ([KotlinCalls#isCall]) calls: the targets of its name that are a function, a constructor or a
    /// class; if the name is a variable (`block()`) or an `object` (`Obj()`, which is not constructed), the `invoke`
    /// that the call resolves to. Empty if unresolved.
    static @NotNull List<PsiElement> called(@NotNull PsiElement call) {
        return called(call, KotlinTargets::of);
    }

    /// [#called(PsiElement)], with the targets of each element from `targets` ([#of], or what a walk keeps of it so
    /// that a name is resolved once); `targets` must not give a list that it changes later.
    static @NotNull List<PsiElement> called(@NotNull PsiElement call,
                                            @NotNull Function<PsiElement, List<PsiElement>> targets) {
        final PsiElement name = nameOf(call);
        final List<PsiElement> called = name == null ? new ArrayList<>()
                : callable(new ArrayList<>(targets.apply(name)));
        if (called.isEmpty() && call instanceof KtCallExpression) {
            // the call of a variable or of an expression: what resolves is the `invoke` of the call itself
            return callable(new ArrayList<>(targets.apply(call)));
        }
        return called;
    }

    /// Whether the call creates an object: one of [#called] is a constructor or a class, of Kotlin or of Java.
    static boolean createsObject(@NotNull PsiElement call) {
        for (final PsiElement target : called(call)) {
            if (target instanceof KtConstructor<?> || target instanceof KtClassOrObject || target instanceof PsiClass
                    || target instanceof PsiMethod method && method.isConstructor()) {
                return true;
            }
        }
        return false;
    }

    // The element that names what the call calls
    private static @Nullable PsiElement nameOf(PsiElement call) {
        return switch (call) {
            case KtCallExpression expression -> expression.getCalleeExpression();
            case KtBinaryExpression binary -> binary.getOperationReference();
            case KtConstructorDelegationCall delegation -> delegation.getCalleeExpression();
            case KtSuperTypeCallEntry entry -> entry.getCalleeExpression().getConstructorReferenceExpression();
            default -> null;
        };
    }

    // The targets that are a function, a constructor or a class; an `object` is not one, as it is never constructed
    private static List<PsiElement> callable(List<PsiElement> targets) {
        targets.removeIf(target -> !(target instanceof KtNamedFunction || target instanceof KtConstructor<?>
                || target instanceof KtClassOrObject && !(target instanceof KtObjectDeclaration)
                || target instanceof PsiMethod || target instanceof PsiClass));
        return targets;
    }
}
