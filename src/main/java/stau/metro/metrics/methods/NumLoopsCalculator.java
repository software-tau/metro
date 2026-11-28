package stau.metro.metrics.methods;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.MethodTraits;

/// The loops of the method, at any depth, those of its lambdas and local and anonymous classes included.
class NumLoopsCalculator implements MethodMeasure {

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
        public void visitForStatement(final @NotNull PsiForStatement statement) {
            count++;
            super.visitForStatement(statement);
        }

        @Override
        public void visitForeachStatement(final @NotNull PsiForeachStatement statement) {
            count++;
            super.visitForeachStatement(statement);
        }

        @Override
        public void visitWhileStatement(final @NotNull PsiWhileStatement statement) {
            count++;
            super.visitWhileStatement(statement);
        }

        @Override
        public void visitDoWhileStatement(final @NotNull PsiDoWhileStatement statement) {
            count++;
            super.visitDoWhileStatement(statement);
        }
    }
}
