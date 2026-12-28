package stau.metro.metrics.kotlin;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiNamedElement;
import com.intellij.psi.PsiReference;
import com.intellij.psi.ResolveResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.idea.references.KtReference;
import org.jetbrains.kotlin.name.FqName;
import org.jetbrains.kotlin.psi.KtArrayAccessExpression;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtConstructor;
import org.jetbrains.kotlin.psi.KtCollectionLiteralExpression;
import org.jetbrains.kotlin.psi.KtConstructorDelegationCall;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry;
import org.jetbrains.kotlin.psi.KtElement;
import org.jetbrains.kotlin.psi.KtForExpression;
import org.jetbrains.kotlin.psi.KtImportDirective;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtObjectDeclaration;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtPrimaryConstructor;
import org.jetbrains.kotlin.psi.KtPropertyDelegate;
import org.jetbrains.kotlin.psi.KtReferenceExpression;
import org.jetbrains.kotlin.psi.KtSimpleNameExpression;
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry;
import org.jetbrains.kotlin.psi.KtTypeAlias;
import org.jetbrains.kotlin.psi.KtTypeReference;
import org.jetbrains.kotlin.psi.KtUserType;
import org.jetbrains.kotlin.psi.KtValueArgument;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/// What the Kotlin references of an element resolve to. The only place of the plugin that resolves Kotlin: through
/// the PSI references of Kotlin (`KtReference` and `multiResolve`), never `resolve()`, which gives `null` when there
/// are several targets. The targets are declarations: of Kotlin (`KtNamedFunction`, `KtPrimaryConstructor`,
/// `KtClass`...), also those of compiled code, or of Java (`PsiMethod`, `PsiClass`...).
final class KotlinTargets {

    /// What a call calls: a function, a constructor or a class by its declaration, or a function that the compiler
    /// generates in a class (`copy`, `component1`, `toString`, `values`...), which has no declaration, by its class and
    /// its name (`generated`; `null` for a declaration). Two calls of `copy` of a class are equal, and those of two
    /// classes are not.
    record Called(@NotNull PsiElement declaration, @Nullable String generated) {

        /// Whether the call creates an object: what it calls is a constructor or a class, of Kotlin or of Java.
        boolean createsObject() {
            return generated == null && (declaration instanceof KtConstructor<?>
                    || declaration instanceof KtClassOrObject || declaration instanceof PsiClass
                    || declaration instanceof PsiMethod method && method.isConstructor());
        }

        /// Whether it is a `componentN` that the compiler generates, which reads a property.
        boolean isComponent() {
            return generated != null && COMPONENT.matcher(generated).matches();
        }
    }

    private static final Pattern COMPONENT = Pattern.compile("component\\d+");
    private static final String INVOKE = "invoke";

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
    /// languages (those of the text of a string literal) are left out. In a copy of a file, a declaration of its own is
    /// always that of the copy.
    static @NotNull List<PsiElement> of(@NotNull PsiElement element) {
        ProgressManager.checkCanceled();
        final Set<PsiElement> targets = new LinkedHashSet<>();
        for (final PsiReference reference : element.getReferences()) {
            if (reference instanceof KtReference kotlin) {
                for (final ResolveResult result : kotlin.multiResolve(false)) {
                    if (result.getElement() != null) {
                        targets.add(inTheCopy(result.getElement(), element));
                    }
                }
            }
        }
        return new ArrayList<>(targets);
    }

    // In a copy of a file (an earlier version of it, or the one that is being committed) that declares the same as the
    // file, the platform takes a name to the declaration of the file, so that `f` is not the function `f` that calls
    // itself: the one at the same place of the copy instead
    private static PsiElement inTheCopy(PsiElement target, PsiElement element) {
        if (!(target instanceof KtDeclaration)) {
            return target;
        }
        final PsiFile copy = element.getContainingFile();
        final PsiFile original = copy.getOriginalFile();
        if (original == copy || target.getContainingFile() != original) {
            return target;
        }
        final Deque<PsiElement> path = new ArrayDeque<>();
        for (PsiElement each = target; each != null && each != original; each = each.getParent()) {
            path.push(each);
        }
        PsiElement same = copy;
        for (final PsiElement each : path) {
            final List<PsiElement> places = childrenLike(each, each.getParent());
            final List<PsiElement> copies = childrenLike(each, same);
            if (places.size() != copies.size() || !places.contains(each)) {
                return target;
            }
            same = copies.get(places.indexOf(each));
        }
        return Objects.equals(((KtDeclaration) target).getName(), ((KtDeclaration) same).getName()) ? same : target;
    }

    private static List<PsiElement> childrenLike(PsiElement element, PsiElement parent) {
        return Arrays.stream(parent.getChildren()).filter(child -> child.getClass() == element.getClass()).toList();
    }

    /// What a call ([KotlinCalls#isCall]) calls: the targets of its name that are a function, a constructor or a
    /// class, a type alias standing for what it creates ([#createdBy]), or the function that the compiler generates in
    /// the class that the name resolves to; if the name is a variable (`block()`) or an `object` (`Obj()`, which is not
    /// constructed), the `invoke` that the call resolves to. Empty if unresolved.
    static @NotNull List<Called> called(@NotNull PsiElement call) {
        return called(call, KotlinTargets::of);
    }

    /// [#called(PsiElement)], with the targets of each element from `targets` ([#of], or what a walk keeps of it so
    /// that a name is resolved once); `targets` must not give a list that it changes later.
    static @NotNull List<Called> called(@NotNull PsiElement call,
                                        @NotNull Function<PsiElement, List<PsiElement>> targets) {
        final PsiElement name = nameOf(call);
        final List<PsiElement> named = name == null ? List.of() : targets.apply(name);
        final List<Called> called = callable(named, name, call);
        if (!called.isEmpty() || !(call instanceof KtCallExpression expression)) {
            return called;
        }
        // the call of a variable or of an expression: what resolves is the `invoke` of the call itself
        final List<Called> invoked = callable(targets.apply(call), null, call);
        if (!invoked.isEmpty()) {
            return invoked;
        }
        // an `invoke` that a type takes from a function type has no declaration but the one in that type
        if (!(name instanceof KtNameReferenceExpression reference)) {
            return callable(KotlinTypes.originals(expression), null, call);
        }
        if (INVOKE.equals(reference.getReferencedName())) {
            return callable(KotlinTypes.originals(reference), null, call);
        }
        return named.isEmpty() ? called : callable(KotlinTypes.originals(expression), null, call);
    }

    /// Whether the call creates an object: one of [#called] is a constructor or a class, of Kotlin or of Java.
    static boolean createsObject(@NotNull PsiElement call) {
        return called(call).stream().anyMatch(Called::createsObject);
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

    // The targets of the name of a call (`null` for those of the call itself) that are a function, a constructor or a
    // class, that of a type alias being its class; an `object` is not one, as it is never constructed. The name of a
    // function that the compiler generates resolves to the class, to its primary constructor or to the property that a
    // `componentN` reads. The `invoke` that a class takes from a function type may resolve to that class too (since
    // 2026.3), which is not what the call calls: nothing here, and the caller asks the compiler
    private static List<Called> callable(List<PsiElement> targets, @Nullable PsiElement name, PsiElement call) {
        final Set<Called> callable = new LinkedHashSet<>();
        for (final PsiElement target : targets) {
            final PsiElement generatedIn = name instanceof KtNameReferenceExpression reference
                    ? generatedIn(target, reference) : null;
            if (generatedIn != null) {
                final String function = ((KtNameReferenceExpression) name).getReferencedName();
                if (!INVOKE.equals(function)) {
                    callable.add(new Called(generatedIn, function));
                }
                continue;
            }
            if (name == null && (target instanceof KtClassOrObject || target instanceof PsiClass)) {
                continue;
            }
            final PsiElement called = target instanceof KtTypeAlias alias ? createdBy(alias, (KtElement) call) : target;
            if (called instanceof KtNamedFunction || called instanceof KtConstructor<?>
                    || called instanceof KtClassOrObject && !(called instanceof KtObjectDeclaration)
                    || called instanceof PsiMethod || called instanceof PsiClass) {
                callable.add(new Called(called, null));
            }
        }
        return new ArrayList<>(callable);
    }

    // The class in which the compiler generates the function with that name, when the name of a call resolves to the
    // target; `null` if the name is that of the target, which the call then creates (or whose `invoke` it calls)
    private static @Nullable PsiElement generatedIn(PsiElement target, KtNameReferenceExpression name) {
        final PsiElement owner = switch (target) {
            case KtPrimaryConstructor constructor -> constructor.getContainingClassOrObject();
            case KtParameter parameter when COMPONENT.matcher(name.getReferencedName()).matches()
                    && parameter.getOwnerFunction() instanceof KtPrimaryConstructor constructor ->
                    constructor.getContainingClassOrObject();
            // `Foo(1)` resolves to the companion object whose `invoke` it calls
            case KtObjectDeclaration object when object.isCompanion() -> null;
            case KtClassOrObject aClass -> aClass;
            case PsiClass aClass -> aClass;
            default -> null;
        };
        if (owner == null) {
            return null;
        }
        final String declared = ((PsiNamedElement) (target instanceof KtParameter ? target : owner)).getName();
        return declared == null || declared.equals(name.getReferencedName()) || declared.equals(importedName(name))
                ? null : owner;
    }

    // The name that an import of the file with the name as its alias gives to it (`import a.Foo as Bar`)
    private static @Nullable String importedName(KtNameReferenceExpression name) {
        final KtImportDirective alias = name.getContainingKtFile().findImportByAlias(name.getReferencedName());
        final FqName imported = alias == null ? null : alias.getImportedFqName();
        return imported == null ? null : imported.shortName().asString();
    }

    /// What a call of the name of the alias creates (`IllegalStateException()`, an alias of the class of Java): the
    /// constructor that it calls, or the class if nobody wrote it. The reference of the call stops at the alias, so the
    /// compiler is asked ([KotlinTypes#aliasedConstructor]); if it does not tell, that is the primary constructor of
    /// the class that the alias names, through other aliases, or that class. `null` if the alias names no class.
    private static @Nullable PsiElement createdBy(KtTypeAlias alias, KtElement call) {
        final PsiElement constructor = KotlinTypes.aliasedConstructor(call);
        if (constructor != null) {
            return constructor;
        }
        final PsiElement named = classOf(alias.getTypeReference());
        return named instanceof KtClass aClass && aClass.getPrimaryConstructor() != null
                ? aClass.getPrimaryConstructor() : named;
    }

    /// The class that the type names, of Kotlin or of Java, through type aliases; `null` if it names none (a type
    /// parameter, a function type) or does not resolve.
    static @Nullable PsiElement classOf(@Nullable KtTypeReference type) {
        final Set<KtTypeAlias> seen = new HashSet<>();
        KtTypeReference current = type;
        while (current != null) {
            final KtNameReferenceExpression name = current.getTypeElement() instanceof KtUserType user
                    && user.getReferenceExpression() instanceof KtNameReferenceExpression reference ? reference : null;
            KtTypeReference next = null;
            for (final PsiElement target : name == null ? List.<PsiElement>of() : of(name)) {
                if (target instanceof KtTypeAlias alias) {
                    next = seen.add(alias) ? alias.getTypeReference() : null;
                } else if (target instanceof KtClassOrObject || target instanceof PsiClass) {
                    return target;
                }
            }
            current = next;
        }
        return null;
    }
}
