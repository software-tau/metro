package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiTypes;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.PsiModificationTracker;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.analysis.api.session.AnalyzeKt;
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol;
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol;
import org.jetbrains.kotlin.analysis.api.symbols.KaPropertySymbol;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtClassBody;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtEnumEntry;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import stau.metro.metrics.dependency.InheritorMap;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/// The accessors that are operations and that Java does not see. The operations are those that
/// [KotlinMembers#isWritten] tells of the methods that Java sees: the accessors with a body and those of an abstract
/// property. The light classes leave out an accessor as they do a function ([KotlinHiddenFunctions]): that of a property
/// whose type is a value class (`Duration`, `UInt`, Compose's `Dp`), of a member of a `value class` or with
/// `@get:JvmSynthetic`.
///
/// The metrics of the operations and `method.overrides` take these from the Kotlin PSI, by the rules that they apply to
/// the methods that Java sees. What overrides what and what a class inherits come from the Analysis API, asked only when
/// the tree shows that there is something to ask: never on the EDT ([KotlinTypes]).
final class KotlinHiddenAccessors {

    /// The getter or the setter of a property, which is not in the tree if the property is abstract.
    record Accessor(@NotNull KtProperty property, boolean isSetter) {

        /// Whether it is that of an abstract property, the only accessor that has no body and is an operation.
        boolean isAbstract() {
            return KotlinMembers.isAbstractProperty(property);
        }

        boolean isPrivate() {
            return property.hasModifier(KtTokens.PRIVATE_KEYWORD)
                    || isSetter && property.getSetter() != null
                    && property.getSetter().hasModifier(KtTokens.PRIVATE_KEYWORD);
        }

        private boolean isOperation() {
            if (isAbstract()) {
                return !isSetter || property.isVar();
            }
            final KtPropertyAccessor written = isSetter ? property.getSetter() : property.getGetter();
            return written != null && written.hasBody();
        }
    }

    private KotlinHiddenAccessors() {
    }

    /// The accessors that Java does not see of the properties that the body of the class declares, in order; none for a
    /// class without a node ([KotlinGraph#nodes]). Kept until the PSI changes.
    static @NotNull List<Accessor> declaredIn(@NotNull KtClassOrObject aClass) {
        return CachedValuesManager.getCachedValue(aClass, () -> CachedValueProvider.Result.create(
                List.copyOf(computeDeclared(aClass)), PsiModificationTracker.MODIFICATION_COUNT));
    }

    private static List<Accessor> computeDeclared(KtClassOrObject aClass) {
        final List<Accessor> accessors = new ArrayList<>();
        for (final KtDeclaration declaration : aClass.getDeclarations()) {
            if (declaration instanceof KtProperty property && property.getName() != null) {
                for (final boolean isSetter : new boolean[]{false, true}) {
                    final Accessor accessor = new Accessor(property, isSetter);
                    if (accessor.isOperation()) {
                        accessors.add(accessor);
                    }
                }
            }
        }
        final PsiClass node = accessors.isEmpty() ? null : nodeOf(aClass);
        if (node == null) {
            return List.of();
        }
        final Set<Accessor> seen = new HashSet<>();
        for (final PsiMethod method : node.getMethods()) {
            final PsiElement declaration = method.getNavigationElement();
            final KtProperty property = declaration instanceof KtPropertyAccessor accessor ? accessor.getProperty()
                    : declaration instanceof KtProperty itself ? itself : null;
            if (property != null) {
                seen.add(new Accessor(property, PsiTypes.voidType().equals(method.getReturnType())));
            }
        }
        accessors.removeIf(seen::contains);
        return accessors;
    }

    private static @Nullable PsiClass nodeOf(KtClassOrObject aClass) {
        return aClass.getContainingKtFile().isCompiled() || aClass.getContainingKtFile().isScript() ? null
                : KotlinGraph.nodes(aClass.getContainingKtFile()).get(aClass);
    }

    // The class whose body declares the property; `null` for a top-level or a local one and one of an enum entry body
    private static @Nullable KtClassOrObject ownerOf(KtProperty property) {
        return property.getParent() instanceof KtClassBody body && body.getParent() instanceof KtClassOrObject owner
                && !(owner instanceof KtEnumEntry) ? owner : null;
    }

    /// The accessors that Java does not see that the class inherits and does not override, not the private ones, as
    /// [KotlinHiddenFunctions#inherited] for the functions.
    static @NotNull List<Accessor> inherited(@NotNull KtClassOrObject aClass, @NotNull PsiClass node) {
        if (!supertypesHideAccessors(node)) {
            return List.of();
        }
        return AnalyzeKt.analyze(aClass, session -> {
            final List<Accessor> inherited = new ArrayList<>();
            final KaClassSymbol symbol = session.getClassSymbol(aClass);
            if (symbol == null) {
                return inherited;
            }
            final Iterator<KaCallableSymbol> members = session.getMemberScope(symbol).getCallables().iterator();
            while (members.hasNext()) {
                final KaCallableSymbol member = members.next();
                if (member instanceof KaPropertySymbol
                        && session.getFakeOverrideOriginal(member).getPsi() instanceof KtProperty property
                        && ownerOf(property) instanceof KtClassOrObject owner && owner != aClass) {
                    for (final Accessor accessor : declaredIn(owner)) {
                        if (accessor.property() == property && !accessor.isPrivate()) {
                            inherited.add(accessor);
                        }
                    }
                }
            }
            return inherited;
        });
    }

    // Whether a Kotlin class among the supertypes of the node, directly or not, declares an accessor that Java does not
    // see and that is not private
    private static boolean supertypesHideAccessors(PsiClass node) {
        final Set<PsiClass> visited = new HashSet<>();
        final Deque<PsiClass> pending = new ArrayDeque<>(List.of(node.getSupers()));
        while (!pending.isEmpty()) {
            final PsiClass supertype = pending.removeFirst();
            if (!visited.add(supertype)) {
                continue;
            }
            if (supertype.getNavigationElement() instanceof KtClassOrObject kotlin) {
                for (final Accessor accessor : declaredIn(kotlin)) {
                    if (!accessor.isPrivate()) {
                        return true;
                    }
                }
            }
            pending.addAll(List.of(supertype.getSupers()));
        }
        return false;
    }

    /// `method.overrides` of the row of an accessor that Java does not see, by the rules of
    /// `NumOverridesMethodCalculator`: how many of the classes that `InheritorMap` counts as inheritors declare a
    /// property that overrides its own and has the same accessor, written or not, as those that Java sees count too.
    /// `null` if Java sees it or it cannot be overridden: it is private or final, or its class is final.
    static @Nullable Integer overrides(@NotNull KtPropertyAccessor row, @NotNull InheritorMap inheritors) {
        final KtProperty property = row.getProperty();
        final Accessor accessor = new Accessor(property, row.isSetter());
        final KtClassOrObject owner = ownerOf(property);
        final PsiClass node = owner == null ? null : nodeOf(owner);
        if (node == null || !declaredIn(owner).contains(accessor) || node.hasModifierProperty(PsiModifier.FINAL)
                || accessor.isPrivate() || property.hasModifier(KtTokens.FINAL_KEYWORD)
                || !property.hasModifier(KtTokens.OPEN_KEYWORD) && !property.hasModifier(KtTokens.OVERRIDE_KEYWORD)
                && !KotlinRows.isInterface(owner)) {
            return null;
        }
        int overrides = 0;
        for (final PsiClass inheritor : inheritors.getInheritors(node)) {
            if (inheritor.getNavigationElement() instanceof KtClassOrObject kotlin && overrides(kotlin, accessor)) {
                overrides++;
            }
        }
        return overrides;
    }

    // Whether a property of the class, of its body or of its primary constructor, overrides the accessor
    private static boolean overrides(KtClassOrObject aClass, Accessor accessor) {
        final List<KtDeclaration> declarations = new ArrayList<>(aClass.getPrimaryConstructorParameters());
        declarations.addAll(aClass.getDeclarations());
        for (final KtDeclaration declaration : declarations) {
            if ((declaration instanceof KtProperty || declaration instanceof KtParameter)
                    && declaration.hasModifier(KtTokens.OVERRIDE_KEYWORD)
                    && accessor.property().getName().equals(declaration.getName())
                    && (!accessor.isSetter() || isVar(declaration)) && overrides(declaration, accessor.property())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isVar(KtDeclaration property) {
        return property instanceof KtProperty inBody ? inBody.isVar()
                : property instanceof KtParameter inConstructor && inConstructor.isMutable();
    }

    // Whether the candidate overrides the property, directly or not; analysed from the candidate, whose module sees that
    // of the property
    private static boolean overrides(KtDeclaration candidate, KtProperty property) {
        return AnalyzeKt.analyze(candidate, session -> {
            if (session.getSymbol(candidate) instanceof KaCallableSymbol symbol) {
                final Iterator<KaCallableSymbol> overridden = session.getAllOverriddenSymbols(symbol).iterator();
                while (overridden.hasNext()) {
                    if (property.equals(session.getFakeOverrideOriginal(overridden.next()).getPsi())) {
                        return true;
                    }
                }
            }
            return false;
        });
    }
}
