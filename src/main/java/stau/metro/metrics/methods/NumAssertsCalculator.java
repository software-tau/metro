package stau.metro.metrics.methods;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.MethodTraits;

/// The `assert` statements of the method.
class NumAssertsCalculator implements MethodMeasure {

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
        public void visitAssertStatement(final @NotNull PsiAssertStatement statement) {
            count++;
            super.visitAssertStatement(statement);
        }
    }
}
