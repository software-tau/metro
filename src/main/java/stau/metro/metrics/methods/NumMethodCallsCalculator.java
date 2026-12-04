package stau.metro.metrics.methods;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.JavaWalkingVisitor;
import stau.metro.metrics.psi.MethodTraits;

// a call is a call expression or a non-array new; a method reference is not one (DesignComplexityCalculator: it is)
class NumMethodCallsCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        final Visitor visitor = new Visitor();
        method.accept(visitor);
        out.value(visitor.calls);
    }

    private static class Visitor extends JavaWalkingVisitor {

        private int calls = 0;

        @Override
        public void visitMethodCallExpression(@NotNull PsiMethodCallExpression expression) {
            super.visitMethodCallExpression(expression);
            calls++;
        }

        @Override
        public void visitNewExpression(@NotNull PsiNewExpression exp) {
            super.visitNewExpression(exp);
            if (!exp.isArrayCreation()) {
                calls++;
            }
        }
    }
}
