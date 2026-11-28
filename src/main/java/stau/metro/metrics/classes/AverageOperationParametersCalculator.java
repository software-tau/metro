package stau.metro.metrics.classes;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;

/// Formal parameters over the methods written in the class.
class AverageOperationParametersCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        final PsiMethod[] methods = ClassMembers.declaredMethods(aClass);
        int numParameters = 0;
        for (final PsiMethod method : methods) {
            numParameters += method.getParameterList().getParametersCount();
        }
        out.ratio(numParameters, methods.length);
    }
}
