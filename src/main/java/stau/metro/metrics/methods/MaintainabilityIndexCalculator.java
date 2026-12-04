package stau.metro.metrics.methods;

import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.complexity.MaintainabilityIndex;
import stau.metro.metrics.psi.MethodTraits;

/// The maintainability index of each method that is not abstract ([MaintainabilityIndex]), from 0 to 100.
class MaintainabilityIndexCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (!MethodTraits.isAbstract(method)) {
            out.value(MaintainabilityIndex.ofMethod(method, context));
        }
    }
}
