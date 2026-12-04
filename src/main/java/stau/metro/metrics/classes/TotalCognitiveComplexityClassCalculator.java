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
import stau.metro.metrics.psi.MethodTraits;

/// The sum of the cognitive complexity of the methods of the class that are not abstract, over the same methods as
/// `WeightedMethodComplexityCalculator` and with the value of each method row.
class TotalCognitiveComplexityClassCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        int complexity = 0;
        for (PsiMethod method : ClassMembers.declaredMethods(aClass)) {
            if (!MethodTraits.isAbstract(method)) {
                // the body, not the method, as the metric of the method does
                complexity += CognitiveComplexity.calculate(method.getBody());
            }
        }
        out.value(complexity);
    }
}
