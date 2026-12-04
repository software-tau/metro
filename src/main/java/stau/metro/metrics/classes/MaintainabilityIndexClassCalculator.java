package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.complexity.MaintainabilityIndex;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;

/// `class.mi-avg` (`average`) or `class.mi-min`: the mean or the lowest maintainability index of the methods written
/// in the class that have a body ([MaintainabilityIndex]), the methods that `class.ocavg` averages; a class without
/// any has no value.
class MaintainabilityIndexClassCalculator implements ClassMeasure {

    private final boolean average;

    MaintainabilityIndexClassCalculator(boolean average) {
        this.average = average;
    }

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        double sum = 0;
        double minimum = Double.POSITIVE_INFINITY;
        int methods = 0;
        for (final PsiMethod method : ClassMembers.declaredMethods(aClass)) {
            if (method.getBody() != null) {
                final double index = MaintainabilityIndex.ofMethod(method, context);
                sum += index;
                minimum = Math.min(minimum, index);
                methods++;
            }
        }
        if (methods == 0) {
            return;
        }
        if (average) {
            out.ratio(sum, methods);
        } else {
            out.value(minimum);
        }
    }
}
