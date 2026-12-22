package stau.metro.metrics.methods;

import com.intellij.psi.*;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.MethodTraits;

/// The comparisons of the method with the `null` literal through `==` or `!=`.
class NumNullChecksCalculator implements MethodMeasure {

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
        public void visitPolyadicExpression(final @NotNull PsiPolyadicExpression expression) {
            final IElementType operation = expression.getOperationTokenType();
            if (operation == JavaTokenType.EQEQ || operation == JavaTokenType.NE) {
                final PsiExpression[] operands = expression.getOperands();
                // each operator compares what is on its left, a boolean from the second one on, with its right operand
                for (int i = 1; i < operands.length; i++) {
                    if (isNull(operands[i]) || i == 1 && isNull(operands[0])) {
                        count++;
                    }
                }
            }
            super.visitPolyadicExpression(expression);
        }

        private static boolean isNull(final PsiExpression operand) {
            return operand instanceof PsiLiteralExpression literal && PsiTypes.nullType().equals(literal.getType());
        }
    }
}
