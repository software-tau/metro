package stau.metro.metrics.psi;

import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import org.jetbrains.annotations.NotNull;

/// What kind of method a `PsiMethod` is, for the metrics that leave out abstract methods or tell overriding
/// methods from added ones.
public final class MethodTraits {

    private MethodTraits() {
    }

    /// A method with a body of its own to run: not a constructor and not abstract.
    public static boolean isConcreteMethod(PsiMethod method) {
        return method != null && !method.isConstructor() && !isAbstract(method);
    }

    /// Whether one of the methods the method overrides directly is not abstract, so that the method replaces an
    /// inherited implementation (one of `java.lang.Object` included).
    public static boolean hasConcreteSuperMethod(PsiMethod method) {
        for (final PsiMethod superMethod : method.findSuperMethods()) {
            if (!isAbstract(superMethod)) {
                return true;
            }
        }
        return false;
    }

    /// Whether the method is abstract, declared so or implicitly (an interface method without a body, an
    /// annotation element).
    public static boolean isAbstract(@NotNull PsiMethod method) {
        return method.hasModifierProperty(PsiModifier.ABSTRACT);
    }
}
