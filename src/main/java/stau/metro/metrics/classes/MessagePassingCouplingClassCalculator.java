package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethodCallExpression;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.OwnCodeVisitor;

class MessagePassingCouplingClassCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        final Visitor visitor = new Visitor();
        aClass.accept(visitor);
        out.value(visitor.numCalls);
    }

    private static class Visitor extends OwnCodeVisitor {

        private int numCalls = 0;

        @Override
        public void visitMethodCallExpression(@NotNull PsiMethodCallExpression expression) {
            super.visitMethodCallExpression(expression);
            numCalls++;
        }
    }
}
