package stau.metro.metrics.methods;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.MethodTraits;

/// Every statement of the method, those of its lambdas and local and anonymous classes included, but not the empty
/// ones and the blocks.
class NumStatementsCalculator implements MethodMeasure {

    @Override
    public void measure(final @NotNull PsiMethod method, final @NotNull RunContext context, final @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        final Visitor visitor = new Visitor();
        method.accept(visitor);
        out.value(visitor.statements);
    }

    private static final class Visitor extends JavaRecursiveElementWalkingVisitor {

        private int statements = 0;

        @Override
        public void visitStatement(final @NotNull PsiStatement statement) {
            if (!(statement instanceof PsiEmptyStatement) && !(statement instanceof PsiBlockStatement)) {
                statements++;
            }
            super.visitStatement(statement);
        }
    }
}
