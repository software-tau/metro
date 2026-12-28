package stau.metro.metrics.dependency;

import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiNamedElement;
import com.intellij.psi.PsiTypes;
import org.jetbrains.annotations.NotNull;
import stau.metro.metrics.psi.SuperMethods;

import java.util.List;

/// The names of the property that Kotlin code reads or writes in place of calling an accessor: `a.x` for `getX()` and
/// `a.x = 1` for `setX(1)` (its synthetic properties). A reference to the accessor written that way does not have the
/// name of the method, so [BatchedReferenceSearch] searches these names too; which of the occurrences are the accessor
/// is told by resolving them, not here.
final class AccessorProperties {

    private static final String GETTER = "get";
    private static final String BOOLEAN_GETTER = "is";
    private static final String SETTER = "set";

    private AccessorProperties() {
    }

    /// The names that the property of the method may have, other than that of the method itself (the property of
    /// `isActive()` is `isActive`, found as any other reference to the method); empty for a method that Kotlin does not
    /// see as a property: one without the name, the parameters or the result of an accessor, a `static`, a generic or a
    /// `private` one, and one of Kotlin that overrides no function ([#mayOverrideJava]).
    static @NotNull List<String> namesOf(@NotNull PsiMethod method) {
        if (method.isConstructor() || method.hasTypeParameters() || method.hasModifierProperty(PsiModifier.STATIC)
                || method.hasModifierProperty(PsiModifier.PRIVATE)) {
            return List.of();
        }
        final String name = method.getName();
        final int parameters = method.getParameterList().getParametersCount();
        if (isAccessor(name, GETTER) && parameters == 0 && !PsiTypes.voidType().equals(method.getReturnType())) {
            return mayOverrideJava(method) ? List.of(decapitalized(name.substring(GETTER.length()))) : List.of();
        }
        if (isAccessor(name, SETTER) && parameters == 1) {
            final String property = name.substring(SETTER.length());
            return mayOverrideJava(method) ? List.of(decapitalized(property), BOOLEAN_GETTER + property) : List.of();
        }
        return List.of();
    }

    // Whether the method is of Java, or may override one of Java: of the methods that Java sees of Kotlin, which are not
    // physical, only a function that overrides another. The accessor of a Kotlin property is left out, as
    // `ReferencesSearch` finds the uses of the property
    private static boolean mayOverrideJava(PsiMethod method) {
        return method.isPhysical() || !isOfAProperty(method) && !SuperMethods.of(method).isEmpty();
    }

    /// Whether the method is what Java sees of a declaration with another name: the `getX` of a Kotlin `val x`, which
    /// nobody wrote and has no row (or a function that `@JvmName` renames).
    static boolean isOfAProperty(@NotNull PsiMethod method) {
        return !method.isPhysical() && !(method.getNavigationElement() instanceof PsiNamedElement declaration
                && method.getName().equals(declaration.getName()));
    }

    // the prefix and a name that does not start with a small letter: getX and get_x, not getaway nor get
    private static boolean isAccessor(String name, String prefix) {
        if (name.length() == prefix.length() || !name.startsWith(prefix)) {
            return false;
        }
        final char first = name.charAt(prefix.length());
        return !(first >= 'a' && first <= 'z') && Character.isJavaIdentifierStart(first);
    }

    // As Kotlin does: X is x, URL is url and URLPath is urlPath, whose last capital starts the next word
    private static String decapitalized(String name) {
        int capitals = 0;
        while (capitals < name.length() && name.charAt(capitals) >= 'A' && name.charAt(capitals) <= 'Z') {
            capitals++;
        }
        final int first = capitals <= 1 || capitals == name.length() ? capitals : capitals - 1;
        final StringBuilder decapitalized = new StringBuilder(name);
        for (int i = 0; i < first; i++) {
            decapitalized.setCharAt(i, Character.toLowerCase(name.charAt(i)));
        }
        return decapitalized.toString();
    }
}
