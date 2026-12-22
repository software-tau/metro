package stau.metro.metrics.classes;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.complexity.CyclomaticComplexity;

class WeightedMethodComplexityCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        int complexity = 0;
        for (PsiMethod method : ClassMembers.declaredMethods(aClass)) {
            if (!method.hasModifierProperty(PsiModifier.ABSTRACT)) {
                complexity += CyclomaticComplexity.branchesOfMethod(method, context);
            }
        }
        out.value(complexity);
    }
}
