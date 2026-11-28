package stau.metro.metrics.methods;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.dependency.InheritorMap;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.MethodTraits;

/// For an abstract method of a named class or interface, the overriding methods of the scope that have a body.
class NumImplementationsMethodCalculator implements MethodMeasure {

    @Override
    public void measure(final @NotNull PsiMethod method, final @NotNull RunContext context, final @NotNull Measurement out) {
        if (!MethodTraits.isAbstract(method)) {
            return;
        }
        final PsiClass containingClass = method.getContainingClass();
        if (containingClass == null || ClassTraits.isAnonymousOrLocal(containingClass)) {
            return;
        }
        int implementations = 0;
        for (final PsiMethod overriding : context.get(InheritorMap.INPUT).getOverridingMethods(method)) {
            if (!MethodTraits.isAbstract(overriding)) {
                implementations++;
            }
        }
        out.value(implementations);
    }
}
