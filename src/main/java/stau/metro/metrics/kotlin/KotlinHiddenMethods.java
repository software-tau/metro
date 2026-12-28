package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiTypes;
import com.intellij.psi.impl.light.LightMethodBuilder;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.PsiModificationTracker;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.analysis.api.session.AnalyzeKt;
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol;
import org.jetbrains.kotlin.idea.KotlinLanguage;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtConstructor;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtElement;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/// The methods of a class that Java does not see, for the MOOD factors, which ask of every method its visibility and
/// what it overrides: the functions ([KotlinHiddenFunctions]), the constructors, and the accessors of the properties,
/// also those that nobody wrote ([KotlinHiddenAccessors] has only the operations). Each one is a light method with the
/// modifiers that it would have if Java saw it.
final class KotlinHiddenMethods {

    private KotlinHiddenMethods() {
    }

    /// The methods that Java does not see of a class that it sees ([KotlinGraph#classOf]), and the constructors that it
    /// sees as private and are not, in the order of their kinds; none for any other class. The navigation element of
    /// each one is its declaration: the function, the constructor, the property, or the `val` or `var` parameter of the
    /// primary constructor. Kept until the PSI changes.
    static @NotNull List<PsiMethod> of(@NotNull PsiClass aClass) {
        final KtElement declaration = declarationOf(aClass);
        if (declaration == null || !aClass.equals(KotlinGraph.classOf(declaration))) {
            return List.of();
        }
        return CachedValuesManager.getCachedValue(declaration, () -> CachedValueProvider.Result.create(
                List.copyOf(compute(declaration)), PsiModificationTracker.MODIFICATION_COUNT));
    }

    /// Whether the method is one of those of [#of], and not one that Java sees.
    static boolean isHidden(@NotNull PsiMethod method) {
        return method instanceof HiddenMethod;
    }

    /// How many of the methods that somebody wrote and that Java does not see the class of the node inherits.
    static int countInherited(@NotNull PsiClass node) {
        return declarationOf(node) instanceof KtClassOrObject aClass
                && node.equals(KotlinGraph.nodes(aClass.getContainingKtFile()).get(aClass))
                ? KotlinHiddenFunctions.inherited(aClass, node).size()
                + KotlinHiddenAccessors.inherited(aClass, node).size() : 0;
    }

    // The declaration of a class of a Kotlin source file
    private static @Nullable KtElement declarationOf(PsiClass aClass) {
        return !aClass.isPhysical() && aClass.getNavigationElement() instanceof KtElement declaration
                && declaration.getContainingFile() instanceof KtFile file && !file.isCompiled() ? declaration : null;
    }

    private static List<PsiMethod> compute(KtElement declaration) {
        final PsiClass node = KotlinGraph.classOf(declaration);
        final KtClassOrObject aClass = declaration instanceof KtClassOrObject itself ? itself : null;
        final List<KtDeclaration> members = new ArrayList<>();
        if (aClass != null) {
            members.addAll(aClass.getPrimaryConstructorParameters());
            members.addAll(aClass.getDeclarations());
        } else {
            KotlinMembers.filesOf(node, (KtFile) declaration).forEach(part -> members.addAll(part.getDeclarations()));
        }
        final List<PsiMethod> hidden = new ArrayList<>();
        if (aClass instanceof KtClass kotlin && !kotlin.isAnnotation()) {
            final boolean isVisible = !kotlin.isEnum() && !kotlin.isSealed();
            final List<KtConstructor<?>> constructors = new ArrayList<>(aClass.getSecondaryConstructors());
            if (aClass.getPrimaryConstructor() != null) {
                constructors.addFirst(aClass.getPrimaryConstructor());
            }
            for (final KtConstructor<?> constructor : constructors) {
                if (isHidden(constructor, node, isVisible)) {
                    hidden.add(new HiddenMethod(node, constructor, false));
                }
            }
        }
        final Set<PsiElement> seen = new HashSet<>();
        final Set<PsiElement> getters = new HashSet<>();
        final Set<PsiElement> setters = new HashSet<>();
        for (final PsiMethod method : node.getMethods()) {
            seen.add(method.getNavigationElement());
            final PsiElement property = KotlinMembers.propertyOf(method);
            if (property != null) {
                (KotlinMembers.isSetter(method) ? setters : getters).add(property);
            }
        }
        for (final KtDeclaration member : members) {
            if (member instanceof KtNamedFunction && member.getName() != null && !seen.contains(member)) {
                hidden.add(new HiddenMethod(node, member, false));
            }
            if (hasAccessor(member, false) && !getters.contains(member)) {
                hidden.add(new HiddenMethod(node, member, false));
            }
            if (hasAccessor(member, true) && !setters.contains(member)) {
                hidden.add(new HiddenMethod(node, member, true));
            }
        }
        return hidden;
    }

    // Whether Java does not see the constructor, or sees as private one that is not: that of a class with a value class
    // among its parameters. Those of an enum and of a sealed class are not `isVisible` without a modifier
    private static boolean isHidden(KtConstructor<?> constructor, PsiClass node, boolean isVisible) {
        for (final PsiMethod seen : node.getConstructors()) {
            if (seen.getNavigationElement() == constructor) {
                return isVisible && !isPrivate(constructor) && seen.hasModifierProperty(PsiModifier.PRIVATE);
            }
        }
        return true;
    }

    // Whether the member is a property with a getter or a setter: a private accessor without code is none, and neither
    // are those of a `const val` or of a `@JvmField` property, which is its field
    private static boolean hasAccessor(KtDeclaration member, boolean isSetter) {
        final KtPropertyAccessor written = accessorOf(member, isSetter);
        return switch (member) {
            case KtProperty property -> (!isSetter || property.isVar())
                    && !property.hasModifier(KtTokens.CONST_KEYWORD) && !KotlinMembers.isJvmField(property)
                    && (!isPrivate(property) && (written == null || !isPrivate(written))
                    || written != null && written.hasBody());
            case KtParameter parameter -> parameter.hasValOrVar() && (!isSetter || parameter.isMutable())
                    && !isPrivate(parameter) && !KotlinMembers.isJvmField(parameter)
                    && !(parameter.getOwnerFunction() instanceof KtConstructor<?> constructor
                    && constructor.getContainingClassOrObject().isAnnotation());
            default -> false;
        };
    }

    private static @Nullable KtPropertyAccessor accessorOf(KtDeclaration member, boolean isSetter) {
        return !(member instanceof KtProperty property) ? null : isSetter ? property.getSetter() : property.getGetter();
    }

    private static boolean isPrivate(KtDeclaration declaration) {
        return declaration.hasModifier(KtTokens.PRIVATE_KEYWORD);
    }

    /// The declarations that the function or the property overrides directly; empty without `override`. The setter of a
    /// `var` overrides nothing of a `val`. Through the Analysis API.
    private static List<PsiElement> overridden(KtDeclaration member) {
        if (!member.hasModifier(KtTokens.OVERRIDE_KEYWORD)) {
            return List.of();
        }
        return AnalyzeKt.analyze(member, session -> {
            final List<PsiElement> overridden = new ArrayList<>();
            if (session.getSymbol(member) instanceof KaCallableSymbol symbol) {
                final Iterator<KaCallableSymbol> supers = session.getDirectlyOverriddenSymbols(symbol).iterator();
                while (supers.hasNext()) {
                    final PsiElement declaration = session.getFakeOverrideOriginal(supers.next()).getPsi();
                    if (declaration != null) {
                        overridden.add(declaration);
                    }
                }
            }
            return overridden;
        });
    }

    /// A method that Java does not see. What it overrides is, for each declaration that it overrides, the method that
    /// Java sees of it or another one like this.
    private static final class HiddenMethod extends LightMethodBuilder {

        private final KtDeclaration member;
        private final boolean isSetter;

        HiddenMethod(PsiClass node, KtDeclaration member, boolean isSetter) {
            super(node.getManager(), KotlinLanguage.INSTANCE, String.valueOf(member.getName()));
            this.member = member;
            this.isSetter = isSetter;
            setContainingClass(node);
            setNavigationElement(member);
            setConstructor(member instanceof KtConstructor<?>);
            if (isSetter) {
                setMethodReturnType(PsiTypes.voidType());
            }
            addModifier(visibility());
            if (member.getParent() instanceof KtFile) {
                addModifier(PsiModifier.STATIC);
            }
            if (!isOverridable(node)) {
                addModifier(PsiModifier.FINAL);
            }
            if (KotlinOverrides.isAbstract(member)) {
                addModifier(PsiModifier.ABSTRACT);
            }
        }

        // An `override` without a visibility of its own has that of what it overrides
        private String visibility() {
            final KtPropertyAccessor accessor = accessorOf(member, isSetter);
            if (isPrivate(member) || accessor != null && isPrivate(accessor)) {
                return PsiModifier.PRIVATE;
            }
            if (member.hasModifier(KtTokens.PROTECTED_KEYWORD)
                    || accessor != null && accessor.hasModifier(KtTokens.PROTECTED_KEYWORD)) {
                return PsiModifier.PROTECTED;
            }
            if (!member.hasModifier(KtTokens.PUBLIC_KEYWORD) && !member.hasModifier(KtTokens.INTERNAL_KEYWORD)) {
                for (final PsiMethod overridden : findSuperMethods()) {
                    return overridden.hasModifierProperty(PsiModifier.PROTECTED)
                            ? PsiModifier.PROTECTED : PsiModifier.PUBLIC;
                }
            }
            return PsiModifier.PUBLIC;
        }

        private boolean isOverridable(PsiClass node) {
            return !node.hasModifierProperty(PsiModifier.FINAL) && !hasModifierProperty(PsiModifier.PRIVATE)
                    && !member.hasModifier(KtTokens.FINAL_KEYWORD) && (node.isInterface()
                    || member.hasModifier(KtTokens.OPEN_KEYWORD) || member.hasModifier(KtTokens.ABSTRACT_KEYWORD)
                    || member.hasModifier(KtTokens.OVERRIDE_KEYWORD));
        }

        @Override
        public PsiMethod @NotNull [] findSuperMethods() {
            final List<PsiMethod> supers = new ArrayList<>();
            for (final PsiElement overridden : overridden(member)) {
                final PsiMethod method = overridden instanceof PsiMethod ofJava ? ofJava : methodOf(overridden);
                if (method != null) {
                    supers.add(method);
                }
            }
            return supers.toArray(PsiMethod.EMPTY_ARRAY);
        }

        // The method of the node of the declaration, seen by Java or not, that is the function or the same accessor
        private @Nullable PsiMethod methodOf(PsiElement declaration) {
            final KtClassOrObject aClass = PsiTreeUtil.getParentOfType(declaration, KtClassOrObject.class);
            final PsiClass owner = aClass == null || aClass.getContainingKtFile().isCompiled() ? null
                    : KotlinGraph.classOf(aClass);
            if (owner == null) {
                return null;
            }
            final List<PsiMethod> methods = new ArrayList<>(List.of(owner.getMethods()));
            methods.addAll(of(owner));
            for (final PsiMethod method : methods) {
                if ((method.getNavigationElement() == declaration || KotlinMembers.propertyOf(method) == declaration)
                        && (declaration instanceof KtNamedFunction || KotlinMembers.isSetter(method) == isSetter)) {
                    return method;
                }
            }
            return null;
        }
    }
}
