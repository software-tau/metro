package stau.metro.metrics.psi;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.InheritanceUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.LanguageSupport;
import stau.metro.core.LanguageSupport.UnseenOverride;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/// Which methods a method overrides, whatever its language: those that `PsiMethod#findSuperMethods` finds by their
/// signature and, for a class of a language support, those that only the language tells
/// ([LanguageSupport#unseenOverrides]).
public final class SuperMethods {

    private SuperMethods() {
    }

    /// The methods that the method overrides directly, as Java sees them.
    public static @NotNull List<PsiMethod> of(@NotNull PsiMethod method) {
        for (final UnseenOverride override : unseenOverrides(method.getContainingClass())) {
            if (method.equals(override.method())) {
                return override.overridden();
            }
        }
        return List.of(method.findSuperMethods());
    }

    /// The members of the class that override methods without Java telling it, of the first registered support that has
    /// some; none for a class of Java.
    public static @NotNull List<UnseenOverride> unseenOverrides(@Nullable PsiClass aClass) {
        if (aClass == null || aClass.isPhysical()) {
            return List.of();
        }
        for (final LanguageSupport support : LanguageSupport.EXTENSION_POINT_NAME.getExtensionList()) {
            final List<UnseenOverride> overrides = support.unseenOverrides(aClass);
            if (!overrides.isEmpty()) {
                return overrides;
            }
        }
        return List.of();
    }

    /// The methods that the class does not inherit because a member of it, or of one of its supertypes, overrides them,
    /// directly or not, without Java telling it.
    public static @NotNull Set<PsiMethod> unseenOverridden(@NotNull PsiClass aClass) {
        final Set<PsiClass> classes = new LinkedHashSet<>();
        classes.add(aClass);
        InheritanceUtil.getSuperClasses(aClass, classes, true);
        final Set<PsiMethod> direct = new LinkedHashSet<>();
        for (final PsiClass each : classes) {
            for (final UnseenOverride override : unseenOverrides(each)) {
                direct.addAll(override.overridden());
            }
        }
        return direct.isEmpty() ? Set.of() : withTheirs(direct);
    }

    /// The methods and those that they override, directly or not.
    public static @NotNull Set<PsiMethod> withTheirs(@NotNull Collection<PsiMethod> methods) {
        final Set<PsiMethod> all = new HashSet<>();
        final Deque<PsiMethod> pending = new ArrayDeque<>(methods);
        while (!pending.isEmpty()) {
            final PsiMethod method = pending.removeFirst();
            if (all.add(method)) {
                pending.addAll(of(method));
            }
        }
        return all;
    }
}
