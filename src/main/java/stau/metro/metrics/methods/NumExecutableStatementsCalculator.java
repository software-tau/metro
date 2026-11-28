package stau.metro.metrics.methods;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.MethodTraits;

/// The statements that produce code of their own: expressions, declarations, `assert`, `return` and `throw`, those of the lambdas and
/// local and anonymous classes of the method included. `yield` is a control statement, not an executable one.
class NumExecutableStatementsCalculator implements MethodMeasure {

    @Override
    public void measure(final @NotNull PsiMethod method, final @NotNull RunContext context, final @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        out.value(count(method));
    }

    static int count(final @NotNull PsiMethod method) {
        final Visitor visitor = new Visitor();
        method.accept(visitor);
        return visitor.executable;
    }

    private static final class Visitor extends JavaRecursiveElementWalkingVisitor {

        private int executable = 0;

        @Override
        public void visitStatement(final @NotNull PsiStatement statement) {
            if (statement instanceof PsiExpressionStatement || statement instanceof PsiExpressionListStatement
                    || statement instanceof PsiDeclarationStatement || statement instanceof PsiAssertStatement
                    || statement instanceof PsiReturnStatement || statement instanceof PsiThrowStatement) {
                executable++;
            }
            super.visitStatement(statement);
        }
    }
}
