package stau.metro.metrics.methods;

import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.complexity.CyclomaticComplexity;
import stau.metro.metrics.psi.MethodTraits;

/// McCabe's complexity with every decision.
class CyclomaticComplexityCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (!MethodTraits.isAbstract(method)) {
            out.value(CyclomaticComplexity.ofMethod(method, context));
        }
    }
}
