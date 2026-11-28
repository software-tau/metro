package stau.metro.metrics.methods;

import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.complexity.CognitiveComplexity;
import stau.metro.metrics.psi.MethodTraits;

class CognitiveComplexityCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (!MethodTraits.isAbstract(method)) {
            // the body, not the method: visitMethod nests, so every increment would get one level more
            out.value(CognitiveComplexity.calculate(method.getBody()));
        }
    }
}
