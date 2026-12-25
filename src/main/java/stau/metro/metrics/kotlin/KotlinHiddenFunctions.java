package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiTypes;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.PsiModificationTracker;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.analysis.api.session.AnalyzeKt;
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol;
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol;
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedFunctionSymbol;
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbolModality;
import org.jetbrains.kotlin.analysis.api.symbols.KaVariableSymbol;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtClassBody;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtEnumEntry;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import stau.metro.metrics.dependency.InheritorMap;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/// The functions that Java does not see: the function rows of a class with a node, or of the file class
/// ([KotlinGraph#nodes]), for which the node has no method. The light classes leave out an `inline` function with a
/// `reified` type parameter, one with a value class in its signature (`Duration`, `UInt`, Compose's `Dp`: its JVM
/// name is mangled), a member of a `value class` and a `@JvmSynthetic` one, which Java code cannot call either.
///
/// The metrics that ask Java about a method (operations, calls, overrides, tests) take what Java gives for the rest
/// and these from the Kotlin PSI. Which function overrides which, and the members that a class inherits, come from the
/// Analysis API, asked only when the tree shows that there is something to ask (an `override` function, a supertype
/// with such functions, an inheritor with an `override` of the same name): never on the EDT ([KotlinTypes]).
final class KotlinHiddenFunctions {

    /// A function that a function overrides directly: a `KtNamedFunction` (that Java sees or not) or a `PsiMethod`
    /// of Java, and whether it is abstract.
    record Super(@NotNull PsiElement declaration, boolean isAbstract) {
    }

    private KotlinHiddenFunctions() {
    }

    /// Whether the method row is a function that Java does not see: a named function of a class with a node (not of
    /// an enum entry body, a local class or an object expression) or of the file class, that is the navigation
    /// element of no method of the nodes of its file.
    static boolean isHidden(@NotNull KtDeclaration method) {
        return method instanceof KtNamedFunction function && function.getContainingFile() instanceof KtFile file
                && !file.isCompiled() && !file.isScript() && hidden(file).contains(function);
    }

    /// The functions of the file that Java does not see ([#isHidden]). Kept until the PSI changes.
    private static @NotNull Set<KtNamedFunction> hidden(@NotNull KtFile file) {
        return CachedValuesManager.getCachedValue(file, () -> CachedValueProvider.Result.create(
                Collections.unmodifiableSet(computeHidden(file)), PsiModificationTracker.MODIFICATION_COUNT));
    }

    private static Set<KtNamedFunction> computeHidden(KtFile file) {
        final Set<PsiElement> seen = new HashSet<>();
        for (final PsiClass node : KotlinGraph.nodes(file).values()) {
            for (final PsiMethod method : node.getMethods()) {
                seen.add(method.getNavigationElement());
            }
        }
        final Set<KtNamedFunction> hidden = new HashSet<>();
        for (final KtDeclaration method : KotlinRows.methods(file)) {
            if (method instanceof KtNamedFunction function && function.getName() != null && !seen.contains(function)
                    && nodeOf(function) != null) {
                hidden.add(function);
            }
        }
        return hidden;
    }

    /// The node of the class whose member the function is, or of the file class for a top-level function; `null`
    /// for any other function (local, of an enum entry body, of a local class or an object expression) and for one
    /// of a compiled file or of a script.
    static @Nullable PsiClass nodeOf(@NotNull KtNamedFunction function) {
        final PsiFile containingFile = function.getContainingFile();
        if (!(containingFile instanceof KtFile file) || file.isCompiled() || file.isScript()) {
            return null;
        }
        final PsiElement parent = function.getParent();
        if (parent == file) {
            return KotlinGraph.nodes(file).get(file);
        }
        final KtClassOrObject owner = ownerOf(function);
        return owner == null ? null : KotlinGraph.nodes(file).get(owner);
    }

    /// The class whose body declares the function; `null` for a top-level or a local function and for one of an
    /// enum entry body.
    static @Nullable KtClassOrObject ownerOf(@NotNull KtNamedFunction function) {
        return function.getParent() instanceof KtClassBody body && body.getParent() instanceof KtClassOrObject owner
                && !(owner instanceof KtEnumEntry) ? owner : null;
    }

    /// The functions that Java does not see declared in the body of the class, in order.
    static @NotNull List<KtNamedFunction> declaredIn(@NotNull KtClassOrObject aClass) {
        final List<KtNamedFunction> hidden = new ArrayList<>();
        for (final KtDeclaration declaration : aClass.getDeclarations()) {
            if (declaration instanceof KtNamedFunction function && isHidden(function)) {
                hidden.add(function);
            }
        }
        return hidden;
    }

    static boolean isPrivate(@NotNull KtNamedFunction function) {
        return function.hasModifier(KtTokens.PRIVATE_KEYWORD);
    }

    /// The functions that the function overrides directly, as `PsiMethod#findSuperMethods` gives them for Java;
    /// empty for a function without `override`, which overrides nothing. Through the Analysis API.
    static @NotNull List<Super> supers(@NotNull KtNamedFunction function) {
        if (!function.hasModifier(KtTokens.OVERRIDE_KEYWORD)) {
            return List.of();
        }
        return AnalyzeKt.analyze(function, session -> {
            final List<Super> supers = new ArrayList<>();
            final Iterator<KaCallableSymbol> overridden =
                    session.getDirectlyOverriddenSymbols(session.getSymbol(function)).iterator();
            while (overridden.hasNext()) {
                final KaCallableSymbol original = session.getFakeOverrideOriginal(overridden.next());
                final PsiElement declaration = original.getPsi();
                if (declaration != null) {
                    supers.add(new Super(declaration, original.getModality() == KaSymbolModality.ABSTRACT));
                }
            }
            return supers;
        });
    }

    /// The declarations that a method that Java sees of a class without a node overrides directly, when Java may not
    /// see them all ([KotlinGraph#hasEverySupertype]). Empty for a method without `override`, and for one whose
    /// overridden methods Java gives. The accessors of a property override those that the property it overrides has, and
    /// a function that Java does not see ([#isHidden]) is none. Through the Analysis API.
    static @NotNull List<PsiElement> unseenSupers(@NotNull PsiMethod method) {
        final KtDeclaration member = switch (method.getNavigationElement()) {
            case KtPropertyAccessor accessor -> accessor.getProperty();
            case KtDeclaration declaration -> declaration;
            case null, default -> null;
        };
        final KtClassOrObject owner = member == null ? null : PsiTreeUtil.getParentOfType(member, KtClassOrObject.class);
        if (owner == null || !member.hasModifier(KtTokens.OVERRIDE_KEYWORD) || method.getContainingClass() == null
                || KotlinGraph.hasEverySupertype(method.getContainingClass(), owner)
                && method.findSuperMethods().length > 0) {
            return List.of();
        }
        final boolean setter = member instanceof KtProperty && PsiTypes.voidType().equals(method.getReturnType());
        return AnalyzeKt.analyze(member, session -> {
            final List<PsiElement> supers = new ArrayList<>();
            if (!(session.getSymbol(member) instanceof KaCallableSymbol symbol)) {
                return supers;
            }
            final Iterator<KaCallableSymbol> overridden = session.getDirectlyOverriddenSymbols(symbol).iterator();
            while (overridden.hasNext()) {
                final KaCallableSymbol original = session.getFakeOverrideOriginal(overridden.next());
                if (original.getPsi() != null
                        && !(setter && original instanceof KaVariableSymbol property && property.isVal())
                        && !(original.getPsi() instanceof KtNamedFunction function && isHidden(function))) {
                    supers.add(original.getPsi());
                }
            }
            return supers;
        });
    }

    /// Whether one of the functions that the function overrides directly is not abstract, as
    /// `MethodTraits.hasConcreteSuperMethod` for Java.
    static boolean hasConcreteSuper(@NotNull KtNamedFunction function) {
        for (final Super overridden : supers(function)) {
            if (!overridden.isAbstract()) {
                return true;
            }
        }
        return false;
    }

    /// What `MethodCallMap` asks of a function that Java does not see: the declarations that it overrides directly,
    /// each the method that Java sees for it, or the function itself if Java does not see it either.
    static @NotNull List<PsiElement> callSupers(@NotNull PsiElement declaration) {
        if (!(declaration instanceof KtNamedFunction function)) {
            return List.of();
        }
        final List<PsiElement> supers = new ArrayList<>();
        for (final Super overridden : supers(function)) {
            switch (overridden.declaration()) {
                case PsiMethod method -> supers.add(method);
                case KtNamedFunction kotlin -> {
                    final PsiMethod method = KotlinGraph.methodOf(kotlin);
                    if (method != null) {
                        supers.add(method);
                    } else if (isHidden(kotlin)) {
                        supers.add(kotlin);
                    }
                }
                default -> {
                }
            }
        }
        return supers;
    }

    /// The functions that Java does not see that the class inherits and does not override, one per signature, as
    /// `ClassMembers.memberMethods` takes the inherited methods: not the private ones. Through the Analysis API
    /// (the member scope of the class), asked only if a Kotlin supertype of the node declares such a function.
    static @NotNull List<KtNamedFunction> inherited(@NotNull KtClassOrObject aClass, @NotNull PsiClass node) {
        if (!supertypesHideFunctions(node)) {
            return List.of();
        }
        return AnalyzeKt.analyze(aClass, session -> {
            final List<KtNamedFunction> inherited = new ArrayList<>();
            final KaClassSymbol symbol = session.getClassSymbol(aClass);
            if (symbol == null) {
                return inherited;
            }
            final Iterator<KaCallableSymbol> members = session.getMemberScope(symbol).getCallables().iterator();
            while (members.hasNext()) {
                final KaCallableSymbol member = members.next();
                if (member instanceof KaNamedFunctionSymbol
                        && session.getFakeOverrideOriginal(member).getPsi() instanceof KtNamedFunction function
                        && ownerOf(function) != aClass && !isPrivate(function) && isHidden(function)) {
                    inherited.add(function);
                }
            }
            return inherited;
        });
    }

    // Whether a Kotlin class among the supertypes of the node, directly or not, declares a function that Java does
    // not see and that is not private
    private static boolean supertypesHideFunctions(PsiClass node) {
        final Set<PsiClass> visited = new HashSet<>();
        final Deque<PsiClass> pending = new ArrayDeque<>(List.of(node.getSupers()));
        while (!pending.isEmpty()) {
            final PsiClass supertype = pending.removeFirst();
            if (!visited.add(supertype)) {
                continue;
            }
            if (supertype.getNavigationElement() instanceof KtClassOrObject kotlin) {
                for (final KtNamedFunction function : declaredIn(kotlin)) {
                    if (!isPrivate(function)) {
                        return true;
                    }
                }
            }
            pending.addAll(List.of(supertype.getSupers()));
        }
        return false;
    }

    /// Whether the function can be overridden, as a `PsiMethod` that is not `final`, `private` or `static` in a class
    /// that is not `final`: a function of a class (not top-level, which is `static`) that is `open`, `abstract`, an
    /// `override` without `final`, or a member of an interface; and whose class is not final for Java (the node).
    static boolean isOverridable(@NotNull KtNamedFunction function) {
        final KtClassOrObject owner = ownerOf(function);
        final PsiClass node = nodeOf(function);
        if (owner == null || node == null || node.hasModifierProperty(PsiModifier.FINAL) || isPrivate(function)
                || function.hasModifier(KtTokens.FINAL_KEYWORD)) {
            return false;
        }
        return function.hasModifier(KtTokens.OPEN_KEYWORD) || function.hasModifier(KtTokens.ABSTRACT_KEYWORD)
                || function.hasModifier(KtTokens.OVERRIDE_KEYWORD) || KotlinRows.isInterface(owner);
    }

    /// The functions that override the function, directly or not, in the classes that `InheritorMap` counts as
    /// inheritors of its node, as `InheritorMap.getOverridingMethods` does for a method: an `override` function of
    /// the same name in a Kotlin inheritor that, for the Analysis API, overrides it. A Java class cannot override
    /// it, as it does not see it.
    static @NotNull List<KtNamedFunction> overriding(@NotNull KtNamedFunction function,
                                                     @NotNull InheritorMap inheritors) {
        final PsiClass node = nodeOf(function);
        if (node == null || ownerOf(function) == null) {
            return List.of();
        }
        final List<KtNamedFunction> overriding = new ArrayList<>();
        for (final PsiClass inheritor : inheritors.getInheritors(node)) {
            if (!(inheritor.getNavigationElement() instanceof KtClassOrObject kotlin)) {
                continue;
            }
            for (final KtDeclaration declaration : kotlin.getDeclarations()) {
                if (declaration instanceof KtNamedFunction candidate
                        && candidate.hasModifier(KtTokens.OVERRIDE_KEYWORD)
                        && function.getName().equals(candidate.getName()) && overrides(candidate, function)) {
                    overriding.add(candidate);
                }
            }
        }
        return overriding;
    }

    // Whether the candidate overrides the function, directly or not; analysed from the candidate, whose module sees
    // that of the function
    private static boolean overrides(KtNamedFunction candidate, KtNamedFunction function) {
        return AnalyzeKt.analyze(candidate, session -> {
            final Iterator<KaCallableSymbol> overridden =
                    session.getAllOverriddenSymbols(session.getSymbol(candidate)).iterator();
            while (overridden.hasNext()) {
                if (function.equals(session.getFakeOverrideOriginal(overridden.next()).getPsi())) {
                    return true;
                }
            }
            return false;
        });
    }
}
