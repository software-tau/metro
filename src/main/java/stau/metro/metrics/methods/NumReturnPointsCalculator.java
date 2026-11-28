package stau.metro.metrics.methods;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ControlFlow;
import stau.metro.metrics.psi.MethodTraits;

/// The `return` statements of the method itself (not those of its lambdas and local and anonymous classes), plus the
/// end of a void method or a constructor that the code can reach.
class NumReturnPointsCalculator implements MethodMeasure {

    @Override
    public void measure(final @NotNull PsiMethod method, final @NotNull RunContext context, final @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        final PsiCodeBlock body = method.getBody();
        int returnPoints = 0;
        if (body != null) {
            final Visitor visitor = new Visitor();
            body.accept(visitor);
            returnPoints = visitor.returns;
        }
        if ((method.isConstructor() || PsiTypes.voidType().equals(method.getReturnType())) && mayFallThrough(body)) {
            returnPoints++;
        }
        out.value(returnPoints);
    }

    private static boolean mayFallThrough(final PsiCodeBlock body) {
        if (body == null) {
            return true;
        }
        for (final PsiStatement statement : body.getStatements()) {
            if (!ControlFlow.mayCompleteNormally(statement)) {
                return false;
            }
        }
        return true;
    }

    private static final class Visitor extends JavaRecursiveElementWalkingVisitor {

        private int returns = 0;

        @Override
        public void visitReturnStatement(final @NotNull PsiReturnStatement statement) {
            returns++;
            super.visitReturnStatement(statement);
        }

        @Override
        public void visitLambdaExpression(final @NotNull PsiLambdaExpression expression) {
        }

        @Override
        public void visitClass(final @NotNull PsiClass aClass) {
        }
    }
}
