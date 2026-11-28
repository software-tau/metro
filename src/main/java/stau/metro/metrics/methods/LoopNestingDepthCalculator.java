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
        final Visitor visitor = new Visitor();
        method.accept(visitor);
        out.value(visitor.max);
    }

    private static final class Visitor extends JavaRecursiveElementVisitor {

        private int depth = 0;
        private int max = 0;

        @Override
        public void visitForStatement(final @NotNull PsiForStatement statement) {
            enter();
            super.visitForStatement(statement);
            depth--;
        }

        @Override
        public void visitForeachStatement(final @NotNull PsiForeachStatement statement) {
            enter();
            super.visitForeachStatement(statement);
            depth--;
        }

        @Override
        public void visitWhileStatement(final @NotNull PsiWhileStatement statement) {
            enter();
            super.visitWhileStatement(statement);
            depth--;
        }

        @Override
        public void visitDoWhileStatement(final @NotNull PsiDoWhileStatement statement) {
            enter();
            super.visitDoWhileStatement(statement);
            depth--;
        }

        private void enter() {
            depth++;
            max = Math.max(max, depth);
        }
    }
}
