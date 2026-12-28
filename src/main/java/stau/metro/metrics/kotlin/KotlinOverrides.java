package stau.metro.metrics.kotlin;

import com.intellij.openapi.util.Pair;
import com.intellij.psi.HierarchicalMethodSignature;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiPrimitiveType;
import com.intellij.psi.PsiSubstitutor;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.PsiTypes;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.MethodSignature;
import com.intellij.psi.util.MethodSignatureUtil;
import com.intellij.psi.util.PsiModificationTracker;
import com.intellij.psi.util.TypeConversionUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.analysis.api.KaSession;
import org.jetbrains.kotlin.analysis.api.session.AnalyzeKt;
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol;
import org.jetbrains.kotlin.analysis.api.symbols.KaClassKind;
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol;
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedFunctionSymbol;
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbolModality;
import org.jetbrains.kotlin.analysis.api.symbols.KaVariableSymbol;
import org.jetbrains.kotlin.builtins.jvm.JavaToKotlinClassMap;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.name.ClassId;
import org.jetbrains.kotlin.name.Name;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtDelegatedSuperTypeEntry;
import org.jetbrains.kotlin.psi.KtNamedDeclaration;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import stau.metro.core.LanguageSupport.UnseenOverride;
import stau.metro.metrics.psi.ClassTraits;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The members of a Kotlin class that override methods without Java telling it, which compares the signatures that it
/// sees. They are not the same when Kotlin gives a type argument another form in the method that overrides (`f(int)`
/// over the `f(T)` of a supertype of `Int`, `List<String>` over a `List<? extends T>`, a raw type of Java, the result
/// of a `suspend` function) or the function another name (`removeAt` over `List.remove(int)`), or when Java does not
/// see the member ([KotlinHiddenFunctions], [KotlinHiddenAccessors]).
///
/// The Analysis API tells what a member overrides. It is asked only for the classes where Java may be wrong: those with
/// an `override` whose method has no signature like it in the supertypes, or has one with the same types except for the
/// form of a type argument. Never on the EDT ([KotlinTypes]).
final class KotlinOverrides {

    /// The functions and properties of the types of Kotlin that are types of Java that have another name there.
    private static final Map<String, String> NAMES_IN_JAVA = Map.of("removeAt", "remove", "get", "charAt",
            "toByte", "byteValue", "toShort", "shortValue", "toInt", "intValue", "toLong", "longValue",
            "toFloat", "floatValue", "toDouble", "doubleValue", "keys", "keySet", "entries", "entrySet");

    /// The properties of those types whose getter in Java has their name.
    private static final Set<String> PROPERTIES_IN_JAVA = Set.of("size", "length", "values");

    private KotlinOverrides() {
    }

    /// Whether the method of a class of a library is one that the compiler adds to a collection or the like for Java,
    /// which calls the one that is written: `size()`, final, besides `getSize()`.
    static boolean isForJava(@NotNull PsiMethod method) {
        final String name = method.getName();
        return method.hasModifierProperty(PsiModifier.FINAL)
                && (PROPERTIES_IN_JAVA.contains(name) || NAMES_IN_JAVA.containsValue(name))
                && method.getContainingClass() != null && ClassTraits.isCompiled(method.getContainingClass())
                && method.getContainingClass().getNavigationElement() instanceof KtClassOrObject;
    }

    /// The members of a class that Java sees of a Kotlin source file, declared in it, delegated with `by` or inherited
    /// from a superclass, that override methods without Java telling it. Kept until the PSI changes.
    static @NotNull List<UnseenOverride> unseenIn(@NotNull PsiClass aClass) {
        if (!(aClass.getNavigationElement() instanceof KtClassOrObject declaration)
                || declaration.getContainingKtFile().isCompiled()) {
            return List.of();
        }
        return CachedValuesManager.getCachedValue(declaration, () -> CachedValueProvider.Result.create(
                List.copyOf(compute(declaration)), PsiModificationTracker.MODIFICATION_COUNT));
    }

    private static List<UnseenOverride> compute(KtClassOrObject declaration) {
        final PsiClass aClass = KotlinGraph.classSeenOf(declaration);
        if (aClass == null) {
            return List.of();
        }
        final List<KtDeclaration> asked = new ArrayList<>();
        for (final KtDeclaration member : overriding(declaration)) {
            if (!isTold(member, aClass)) {
                asked.add(member);
            }
        }
        final boolean delegates = declaration.getSuperTypeListEntries().stream()
                .anyMatch(KtDelegatedSuperTypeEntry.class::isInstance);
        final Set<Name> inherited = namesInheritedTwice(aClass);
        if (asked.isEmpty() && !delegates && inherited.isEmpty()) {
            return List.of();
        }
        return AnalyzeKt.analyze(declaration, session -> {
            final List<UnseenOverride> overrides = new ArrayList<>();
            for (final KtDeclaration member : asked) {
                if (session.getSymbol(member) instanceof KaCallableSymbol symbol) {
                    add(member, isAbstract(member), originals(session, session.getDirectlyOverriddenSymbols(symbol)
                            .iterator()), aClass, overrides);
                }
            }
            final KaClassSymbol symbol = session.getClassSymbol(declaration);
            if (symbol == null) {
                return overrides;
            }
            if (delegates) {
                for (final KaCallableSymbol original : originals(session,
                        session.getDelegatedMemberScope(symbol).getCallables().iterator())) {
                    if (original.getPsi() != null) {
                        add(original.getPsi(), false, List.of(original), aClass, overrides);
                    }
                }
            }
            if (!inherited.isEmpty()) {
                final Iterator<KaCallableSymbol> members =
                        session.getMemberScope(symbol).callables(inherited).iterator();
                while (members.hasNext()) {
                    addInherited(session, members.next(), aClass, overrides);
                }
            }
            return overrides;
        });
    }

    // The members that the class declares with `override`, in its primary constructor or in its body
    private static List<KtDeclaration> overriding(KtClassOrObject declaration) {
        final List<KtDeclaration> members = new ArrayList<>(declaration.getPrimaryConstructorParameters());
        members.addAll(declaration.getDeclarations());
        members.removeIf(member -> !member.hasModifier(KtTokens.OVERRIDE_KEYWORD)
                || !(member instanceof KtNamedFunction || isProperty(member)));
        return members;
    }

    private static boolean isProperty(Object declaration) {
        return declaration instanceof KtProperty || declaration instanceof KtParameter;
    }

    // Whether the signatures tell Java all that the member overrides: Java sees its method, or its accessors, over
    // another, and no other method of the supertypes could be the same with another form of its types
    private static boolean isTold(KtDeclaration member, PsiClass aClass) {
        if (!isProperty(member)) {
            return isTold(seen(member, false, aClass), aClass, false);
        }
        final boolean isVar = member instanceof KtProperty property && property.isVar()
                || member instanceof KtParameter parameter && parameter.isMutable();
        return isTold(seen(member, false, aClass), aClass, false)
                && (!isVar || isTold(seen(member, true, aClass), aClass, true));
    }

    // `methods` are those that Java sees of the member: more than one for `remove(String)`, which is `remove(Object)`
    // too
    private static boolean isTold(List<PsiMethod> methods, PsiClass aClass, boolean isSetter) {
        final Set<PsiMethod> told = new HashSet<>();
        methods.forEach(method -> addSupers(method.getHierarchicalMethodSignature(), told));
        for (final PsiMethod method : methods) {
            for (final Pair<PsiMethod, PsiSubstitutor> other
                    : aClass.findMethodsAndTheirSubstitutorsByName(method.getName(), true)) {
                if (isOverridable(other.getFirst(), aClass) && !told.contains(other.getFirst())
                        && haveSameTypes(method, other.getFirst(), other.getSecond())) {
                    return false;
                }
            }
        }
        // the setter of a `var` over a `val` overrides nothing
        return !methods.isEmpty() && (isSetter || !told.isEmpty());
    }

    private static void addSupers(HierarchicalMethodSignature signature, Set<PsiMethod> supers) {
        for (final HierarchicalMethodSignature superSignature : signature.getSuperSignatures()) {
            if (supers.add(superSignature.getMethod())) {
                addSupers(superSignature, supers);
            }
        }
    }

    private static boolean isOverridable(PsiMethod method, PsiClass heir) {
        return !heir.equals(method.getContainingClass()) && !method.isConstructor()
                && !method.hasModifierProperty(PsiModifier.STATIC) && !method.hasModifierProperty(PsiModifier.PRIVATE);
    }

    // Whether the methods take the same types, `int` being the same as `Integer` and without their type arguments;
    // those of `other` as a class that inherits it sees them
    private static boolean haveSameTypes(PsiMethod method, PsiMethod other, PsiSubstitutor substitutor) {
        final PsiParameter[] parameters = method.getParameterList().getParameters();
        final PsiParameter[] others = other.getParameterList().getParameters();
        if (parameters.length != others.length) {
            return false;
        }
        for (int i = 0; i < parameters.length; i++) {
            if (!boxed(parameters[i].getType()).equals(boxed(substituted(others[i].getType(), substitutor)))) {
                return false;
            }
        }
        return true;
    }

    // Without arguments for its type parameters, a class has the bounds of these
    private static PsiType substituted(PsiType type, PsiSubstitutor substitutor) {
        final PsiType substituted = substitutor.substitute(type);
        return substituted == null ? type : substituted;
    }

    private static String boxed(PsiType type) {
        final PsiType erased = TypeConversionUtil.erasure(type);
        return erased instanceof PsiPrimitiveType primitive && primitive.getBoxedTypeName() != null
                ? primitive.getBoxedTypeName() : erased.getCanonicalText();
    }

    // The names of the functions that the class may inherit from two supertypes, neither of which overrides the other,
    // and that Java takes for two because one has a primitive type where the other has an argument for a type parameter
    private static Set<Name> namesInheritedTwice(PsiClass aClass) {
        final Set<Name> names = new HashSet<>();
        final PsiClass superclass = aClass.getSuperClass();
        for (final PsiClass anInterface : aClass.getInterfaces()) {
            if (superclass != null && superclass.isInheritor(anInterface, true)) {
                continue;
            }
            for (final PsiMethod method : anInterface.getAllMethods()) {
                if (isOverridable(method, aClass) && hasTypeParameter(method) && isInheritedTwice(method, aClass)) {
                    // the name of the property, for its setter
                    names.add(Name.identifier(method.getNavigationElement() instanceof KtNamedDeclaration kotlin
                            && kotlin.getName() != null ? kotlin.getName() : method.getName()));
                }
            }
        }
        return names;
    }

    private static boolean hasTypeParameter(PsiMethod method) {
        for (final PsiParameter parameter : method.getParameterList().getParameters()) {
            if (parameter.getType() instanceof PsiClassType type && type.resolve() instanceof PsiTypeParameter) {
                return true;
            }
        }
        return false;
    }

    private static boolean isInheritedTwice(PsiMethod method, PsiClass aClass) {
        final List<Pair<PsiMethod, PsiSubstitutor>> all =
                aClass.findMethodsAndTheirSubstitutorsByName(method.getName(), true);
        if (all.stream().anyMatch(other -> aClass.equals(other.getFirst().getContainingClass()))) {
            return false; // one that the class declares is asked by itself
        }
        for (final Pair<PsiMethod, PsiSubstitutor> own : all) {
            for (final Pair<PsiMethod, PsiSubstitutor> other : all) {
                if (own.getFirst().equals(method) && hasPrimitiveParameter(other.getFirst())
                        && isOverridable(other.getFirst(), aClass) && !method.equals(other.getFirst())
                        && haveSameTypes(other.getFirst(), method, own.getSecond())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasPrimitiveParameter(PsiMethod method) {
        for (final PsiParameter parameter : method.getParameterList().getParameters()) {
            if (parameter.getType() instanceof PsiPrimitiveType) {
                return true;
            }
        }
        return false;
    }

    /// Whether the function, or the getter or the setter of the property, replaces an inherited implementation, as
    /// `MethodTraits.hasConcreteSuperMethod` for Java. The setter of a `var` that overrides a `val` overrides nothing.
    static boolean hasConcreteSuper(@NotNull KtDeclaration member, boolean isSetter) {
        if (!member.hasModifier(KtTokens.OVERRIDE_KEYWORD)) {
            return false;
        }
        return AnalyzeKt.analyze(member, session -> {
            if (!(session.getSymbol(member) instanceof KaCallableSymbol symbol)) {
                return false;
            }
            final List<KaCallableSymbol> overridden =
                    originals(session, session.getDirectlyOverriddenSymbols(symbol).iterator());
            overridden.removeIf(each -> isSetter && each instanceof KaVariableSymbol property && property.isVal());
            return overridden.stream().anyMatch(each -> each.getModality() != KaSymbolModality.ABSTRACT
                    && overridden.stream().noneMatch(other -> isNearer(session, other, each)));
        });
    }

    // As `MethodTraits.isNearer` for Java
    private static boolean isNearer(KaSession session, KaCallableSymbol symbol, KaCallableSymbol other) {
        return session.getContainingSymbol(symbol) instanceof KaClassSymbol owner
                && session.getContainingSymbol(other) instanceof KaClassSymbol otherOwner
                && (owner.getClassKind() != KaClassKind.INTERFACE || otherOwner.getClassKind() == KaClassKind.INTERFACE)
                && !owner.equals(otherOwner) && session.isSubClassOf(owner, otherOwner);
    }

    // Each as it is declared, and not as the supertype that inherits it has it
    private static List<KaCallableSymbol> originals(KaSession session, Iterator<KaCallableSymbol> symbols) {
        final List<KaCallableSymbol> originals = new ArrayList<>();
        symbols.forEachRemaining(symbol -> originals.add(session.getFakeOverrideOriginal(symbol)));
        return originals;
    }

    // Adds the function, or the accessors of the property, of the class, with those of Java that it overrides
    private static void add(Object member, boolean isAbstract, List<KaCallableSymbol> overridden, PsiClass aClass,
                            List<UnseenOverride> overrides) {
        for (final boolean isSetter : isProperty(member) ? new boolean[]{false, true} : new boolean[]{false}) {
            final List<PsiMethod> methods = seen(member, isSetter, aClass);
            final PsiMethod known = methods.isEmpty() ? null : methods.getFirst();
            final Set<PsiMethod> supers = new LinkedHashSet<>();
            for (final KaCallableSymbol symbol : overridden) {
                final PsiMethod superMethod = seenByJava(symbol, isSetter, known, aClass);
                if (superMethod != null) {
                    supers.add(superMethod);
                }
            }
            if (methods.isEmpty()) {
                // the method of a delegation `by` to a type of Java or of a library does not say its declaration
                for (final PsiMethod each : aClass.getMethods()) {
                    if (Arrays.stream(each.findSuperMethods()).anyMatch(supers::contains)) {
                        methods.add(each);
                    }
                }
            }
            final PsiMethod method = methods.isEmpty() ? null : methods.getFirst();
            for (final PsiMethod each : methods) {
                supers.addAll(List.of(each.findSuperMethods()));
            }
            addSame(supers, aClass);
            if (!supers.isEmpty() && (method == null || supers.size() > method.findSuperMethods().length)) {
                overrides.add(new UnseenOverride(method, isAbstract, List.copyOf(supers)));
            }
        }
    }

    // Adds the methods that the other supertypes of the class have with the signature of one of `supers`: `List.size`
    // for `AbstractCollection.size` in a class that extends `AbstractList`
    private static void addSame(Set<PsiMethod> supers, PsiClass aClass) {
        final Set<PsiMethod> known = new HashSet<>(supers);
        supers.forEach(each -> addSupers(each.getHierarchicalMethodSignature(), known));
        for (final PsiMethod each : List.copyOf(supers)) {
            final List<Pair<PsiMethod, PsiSubstitutor>> all =
                    aClass.findMethodsAndTheirSubstitutorsByName(each.getName(), true);
            for (final Pair<PsiMethod, PsiSubstitutor> own : all) {
                if (!own.getFirst().equals(each)) {
                    continue;
                }
                final MethodSignature signature = each.getSignature(own.getSecond());
                for (final Pair<PsiMethod, PsiSubstitutor> other : all) {
                    if (isOverridable(other.getFirst(), aClass) && !known.contains(other.getFirst())
                            && MethodSignatureUtil.areSignaturesErasureEqual(signature,
                            other.getFirst().getSignature(other.getSecond()))) {
                        supers.add(other.getFirst());
                        known.add(other.getFirst());
                        addSupers(other.getFirst().getHierarchicalMethodSignature(), known);
                    }
                }
            }
        }
    }

    // Adds the function, or the accessors of the property, that the class inherits from a superclass or an interface,
    // with those of its other supertypes that it is for the class too
    private static void addInherited(KaSession session, KaCallableSymbol member, PsiClass aClass,
                                     List<UnseenOverride> overrides) {
        final List<KaCallableSymbol> versions =
                originals(session, session.getIntersectionOverriddenSymbols(member).iterator());
        final KaCallableSymbol original = session.getFakeOverrideOriginal(member);
        for (final boolean isSetter : original instanceof KaNamedFunctionSymbol ? new boolean[]{false}
                : new boolean[]{false, true}) {
            final PsiMethod inherited = seenByJava(original, isSetter, null, aClass);
            final Set<PsiMethod> supers = new LinkedHashSet<>();
            for (final KaCallableSymbol version : versions) {
                final PsiMethod method = seenByJava(version, isSetter, inherited, aClass);
                if (method != null && !method.equals(inherited)) {
                    supers.add(method);
                }
            }
            if (inherited != null && !supers.isEmpty()) {
                overrides.add(new UnseenOverride(inherited, original.getModality() == KaSymbolModality.ABSTRACT,
                        List.copyOf(supers)));
            }
        }
    }

    // The methods of the class that Java sees of the function, or of the getter or the setter of the property
    private static List<PsiMethod> seen(Object member, boolean isSetter, PsiClass aClass) {
        final List<PsiMethod> methods = new ArrayList<>();
        for (final PsiMethod method : aClass.getMethods()) {
            final Object declaration = method.getNavigationElement() instanceof KtPropertyAccessor accessor
                    ? accessor.getProperty() : method.getNavigationElement();
            if (declaration == member && !method.isConstructor()
                    && (!isProperty(member) || PsiTypes.voidType().equals(method.getReturnType()) == isSetter)) {
                methods.add(method);
            }
        }
        return methods;
    }

    // The method that Java sees of a function, or of an accessor of a property, that `method` overrides; `null` if
    // there is none: Java does not see it, or it is the setter of a `val`
    private static @Nullable PsiMethod seenByJava(KaCallableSymbol overridden, boolean isSetter,
                                                  @Nullable PsiMethod method, PsiClass aClass) {
        if (isSetter && overridden instanceof KaVariableSymbol property && property.isVal()) {
            return null;
        }
        if (overridden.getPsi() instanceof PsiMethod java) {
            return java;
        }
        if (overridden.getPsi() instanceof KtDeclaration declaration
                && !declaration.getContainingKtFile().isCompiled()) {
            final PsiClass owner = KotlinGraph.classSeenOf(declaration);
            final List<PsiMethod> methods = owner == null ? List.of() : seen(declaration, isSetter, owner);
            return methods.isEmpty() ? null : methods.getFirst();
        }
        return ofLibrary(overridden, isSetter, method, aClass);
    }

    // The method of a supertype of a library, by the name of its class and its own in Java
    private static @Nullable PsiMethod ofLibrary(KaCallableSymbol overridden, boolean isSetter,
                                                 @Nullable PsiMethod method, PsiClass aClass) {
        final ClassId owner = overridden.getCallableId() == null ? null : overridden.getCallableId().getClassId();
        if (owner == null) {
            return null;
        }
        final String name = overridden.getCallableId().getCallableName().asString();
        final int parameters = overridden instanceof KaNamedFunctionSymbol function
                ? function.getValueParameters().size() + (function.isSuspend() ? 1 : 0)
                        + (function.getReceiverParameter() == null ? 0 : 1)
                : isSetter ? 1 : 0;
        final String ownerName = nameInJava(owner, parameters);
        for (final PsiClass supertype : InheritanceUtil.getSuperClasses(aClass)) {
            if (!ownerName.equals(supertype.getQualifiedName())) {
                continue;
            }
            for (final String candidate : namesInJava(name, overridden, isSetter)) {
                final List<PsiMethod> methods = new ArrayList<>();
                for (final PsiMethod each : supertype.findMethodsByName(candidate, false)) {
                    if (each.getParameterList().getParametersCount() == parameters
                            && !each.hasModifierProperty(PsiModifier.STATIC)
                            && (method == null || haveSamePrimitives(method, each))) {
                        methods.add(each);
                    }
                }
                if (!methods.isEmpty()) {
                    // of `remove(int)` and `remove(Object)`, `removeAt(int)` is the first
                    return methods.stream().filter(each -> method != null && haveSamePrimitives(each, method))
                            .findFirst().orElse(methods.getFirst());
                }
            }
        }
        return null;
    }

    // The type `suspend (A) -> B` is a `Function2` for Java, whose last parameter is the continuation
    private static String nameInJava(ClassId owner, int parameters) {
        if (owner.asSingleFqName().asString().startsWith("kotlin.coroutines.SuspendFunction")) {
            return "kotlin.jvm.functions.Function" + parameters;
        }
        final ClassId java = JavaToKotlinClassMap.INSTANCE.mapKotlinToJava(owner.asSingleFqName().toUnsafe());
        return (java == null ? owner : java).asSingleFqName().asString();
    }

    private static List<String> namesInJava(String name, KaCallableSymbol overridden, boolean isSetter) {
        final String other = NAMES_IN_JAVA.getOrDefault(name, name);
        if (overridden instanceof KaNamedFunctionSymbol) {
            return List.of(name, other);
        }
        final String capitalized = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        return isSetter ? List.of("set" + (name.startsWith("is") ? name.substring(2) : capitalized))
                : List.of("get" + capitalized, name, other);
    }

    // Whether each parameter of `other` that is of a primitive type has the same in the method that overrides it:
    // `remove(int)` is not what `remove(element: Int)` overrides
    private static boolean haveSamePrimitives(PsiMethod method, PsiMethod other) {
        final PsiParameter[] parameters = method.getParameterList().getParameters();
        final PsiParameter[] others = other.getParameterList().getParameters();
        for (int i = 0; i < Math.min(parameters.length, others.length); i++) {
            if (others[i].getType() instanceof PsiPrimitiveType type && !type.equals(parameters[i].getType())) {
                return false;
            }
        }
        return true;
    }

    /// Whether the function or the property has no code and its subclasses have to write it.
    static boolean isAbstract(@NotNull KtDeclaration member) {
        return switch (member) {
            case KtNamedFunction function -> KotlinComputations.isAbstract(function);
            case KtProperty property -> KotlinMembers.isAbstractProperty(property);
            default -> false;
        };
    }
}
