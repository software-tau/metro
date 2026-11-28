package stau.metro.metrics.methods;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.MethodTraits;

/// The explicit casts and the `instanceof` checks of the method.
class NumTypeCastExpressionsCalculator implements MethodMeasure {

    @Override
    public void measure(final @NotNull PsiMethod method, final @NotNull RunContext context, final @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        final Visitor visitor = new Visitor();
        method.accept(visitor);
        out.value(visitor.count);
    }

    private static final class Visitor extends JavaRecursiveElementWalkingVisitor {

        private int count = 0;

        @Override
        public void visitTypeCastExpression(final @NotNull PsiTypeCastExpression expression) {
            count++;
            super.visitTypeCastExpression(expression);
        }

        @Override
        public void visitInstanceOfExpression(final @NotNull PsiInstanceOfExpression expression) {
            count++;
            super.visitInstanceOfExpression(expression);
        }
    }
}
