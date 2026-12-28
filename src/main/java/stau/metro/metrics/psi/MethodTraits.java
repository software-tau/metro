package stau.metro.metrics.psi;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.LanguageSupport;

import java.util.List;

/// What kind of method a `PsiMethod` is, for the metrics that leave out abstract methods or tell overriding
/// methods from added ones.
public final class MethodTraits {

    private MethodTraits() {
    }

    /// A method with a body of its own to run: not a constructor and not abstract.
    public static boolean isConcreteMethod(PsiMethod method) {
        return method != null && !method.isConstructor() && !isAbstract(method);
    }

    /// Whether one of the methods that the method overrides is not abstract, so that the method replaces an inherited
    /// implementation (one of `java.lang.Object` included). Of the methods that it overrides directly
    /// ([SuperMethods#of]), one that another of them overrides is not looked at: a class that implements an interface
    /// that makes the default method of its superinterface abstract inherits no implementation.
    public static boolean hasConcreteSuperMethod(PsiMethod method) {
        final List<PsiMethod> superMethods = SuperMethods.of(method);
        for (final PsiMethod superMethod : superMethods) {
            if (!isAbstract(superMethod) && superMethods.stream().noneMatch(other -> isNearer(other, superMethod))) {
                return true;
            }
        }
        return false;
    }

    /// Whether the class of the method inherits from that of the other, so that a class that inherits from both has the
    /// former for their signature (JLS 8.4.8). An interface says nothing of the methods of `java.lang.Object`: they are
    /// those that a class inherits from its superclass.
    static boolean isNearer(@NotNull PsiMethod method, @NotNull PsiMethod other) {
        final PsiClass owner = method.getContainingClass();
        final PsiClass otherOwner = other.getContainingClass();
        return owner != null && otherOwner != null && (!owner.isInterface() || otherOwner.isInterface())
                && owner.isInheritor(otherOwner, true);
    }

    /// Whether the method is abstract, declared so or implicitly (an interface method without a body, an
    /// annotation element); not one whose body Java does not see ([LanguageSupport#hasUnseenBody]).
    public static boolean isAbstract(@NotNull PsiMethod method) {
        return method.hasModifierProperty(PsiModifier.ABSTRACT) && (method.isPhysical()
                || LanguageSupport.EXTENSION_POINT_NAME.getExtensionList().stream()
                        .noneMatch(support -> support.hasUnseenBody(method)));
    }
}
