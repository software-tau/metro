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
        final Visitor visitor = new Visitor();
        method.accept(visitor);
        out.value(visitor.max);
    }

    private static final class Visitor extends JavaRecursiveElementVisitor {

        private int depth = 0;
        private int max = 0;

        @Override
        public void visitIfStatement(final @NotNull PsiIfStatement statement) {
            final boolean nests = !ControlFlow.isElseIf(statement);
            if (nests) {
                depth++;
                max = Math.max(max, depth);
            }
            super.visitIfStatement(statement);
            if (nests) {
                depth--;
            }
        }
    }
}
