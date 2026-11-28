package stau.metro.metrics.methods;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.MethodTraits;

class ControlDensityCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        final Visitor visitor = new Visitor();
        method.accept(visitor);
        if (visitor.statements == 0) {
            out.value(0);
        } else {
            out.ratio(visitor.controlStatements, visitor.statements);
        }
    }

    private static class Visitor extends ControlStatementCounter {

        private int statements = 0;

        @Override
        public void visitStatement(@NotNull PsiStatement statement) {
            super.visitStatement(statement);
            if (!(statement instanceof PsiEmptyStatement) &&
                    !(statement instanceof PsiBlockStatement)) {
                statements++;
            }
        }

        @Override
        public void visitSwitchExpression(@NotNull PsiSwitchExpression expression) {
            super.visitSwitchExpression(expression);
            statements++; // not a statement, but every numerator item must be in the denominator
        }
    }
}
