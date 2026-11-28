package stau.metro.metrics.methods;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.complexity.CyclomaticComplexity;
import stau.metro.metrics.psi.MethodTraits;

abstract class AbstractComplexityCalculator implements MethodMeasure {

    /**
     * Whether a decision reduces, so that it does not count: for essential complexity (ev) it has no jump out of it,
     * for design complexity (iv) it calls nothing.
     */
    protected abstract boolean isReducible(PsiElement element);

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (!MethodTraits.isAbstract(method)) {
            out.value(CyclomaticComplexity.calculate(method, element -> !isReducible(element)));
        }
    }
}
