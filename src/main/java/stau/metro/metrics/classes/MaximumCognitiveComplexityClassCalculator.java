package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.complexity.CognitiveComplexity;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;

/// The highest cognitive complexity of a method of the class that has a body, over the same methods as
/// `MaximumOperationComplexityCalculator`; a class without any has no value.
class MaximumCognitiveComplexityClassCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        int maxComplexity = 0;
        int numMethods = 0;
        for (PsiMethod method : ClassMembers.declaredMethods(aClass)) {
            if (method.getBody() != null) {
                maxComplexity = Math.max(maxComplexity, CognitiveComplexity.calculate(method.getBody()));
                numMethods++;
            }
        }
        if (numMethods != 0) {
            out.value(maxComplexity);
        }
    }
}
