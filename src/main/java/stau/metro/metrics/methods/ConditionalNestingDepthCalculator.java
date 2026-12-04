package stau.metro.metrics.methods;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ControlFlow;
import stau.metro.metrics.psi.MethodTraits;

/// The deepest chain of `if` statements, one inside the body of the other; an `else if` stays at the level of its chain.
class ConditionalNestingDepthCalculator implements MethodMeasure {

    @Override
    public void measure(final @NotNull PsiMethod method, final @NotNull RunContext context, final @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        out.value(Nesting.deepest(method, ConditionalNestingDepthCalculator::levels));
    }

    private static int levels(final PsiElement element) {
        return element instanceof PsiIfStatement statement && !ControlFlow.isElseIf(statement) ? 1 : 0;
    }
}
