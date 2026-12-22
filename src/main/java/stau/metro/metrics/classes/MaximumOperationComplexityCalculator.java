package stau.metro.metrics.classes;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.complexity.CyclomaticComplexity;

class MaximumOperationComplexityCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        int maxComplexity = 0;
        int numMethods = 0;
        for (PsiMethod method : ClassMembers.declaredMethods(aClass)) {
            if (method.getBody() != null) {
                maxComplexity = Math.max(maxComplexity, CyclomaticComplexity.branchesOfMethod(method, context));
                numMethods++;
            }
        }
        if (numMethods != 0) {
            out.value(maxComplexity);
        }
    }
}
