package stau.metro.metrics.methods;

import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.complexity.NPathComplexity;
import stau.metro.metrics.psi.MethodTraits;

/// The NPath complexity of each method that is not abstract ([NPathComplexity]), saturated at 10⁹.
class NPathComplexityCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (!MethodTraits.isAbstract(method)) {
            out.value(NPathComplexity.ofMethod(method, context));
        }
    }
}
