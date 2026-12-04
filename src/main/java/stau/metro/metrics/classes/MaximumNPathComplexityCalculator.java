package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.complexity.NPathComplexity;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;

/// `class.npath-max`: the highest NPath complexity of the methods written in the class that have a body
/// ([NPathComplexity]), the methods that `class.ocmax` looks at; a class without any has no value.
class MaximumNPathComplexityCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        long maximum = 0;
        for (final PsiMethod method : ClassMembers.declaredMethods(aClass)) {
            if (method.getBody() != null) {
                maximum = Math.max(maximum, NPathComplexity.ofMethod(method, context));
            }
        }
        if (maximum > 0) {
            out.value(maximum);
        }
    }
}
