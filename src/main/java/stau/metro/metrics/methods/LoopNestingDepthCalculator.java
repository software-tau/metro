package stau.metro.metrics.methods;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.MethodTraits;

/// The deepest chain of loops, one inside the other, in the method.
class LoopNestingDepthCalculator implements MethodMeasure {

    @Override
    public void measure(final @NotNull PsiMethod method, final @NotNull RunContext context, final @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        out.value(Nesting.deepest(method, LoopNestingDepthCalculator::levels));
    }

    // A loop adds a level: for, for-each (without a pattern), while and do-while
    private static int levels(final PsiElement element) {
        return element instanceof PsiForStatement || element instanceof PsiForeachStatement
                || element instanceof PsiWhileStatement || element instanceof PsiDoWhileStatement ? 1 : 0;
    }
}
