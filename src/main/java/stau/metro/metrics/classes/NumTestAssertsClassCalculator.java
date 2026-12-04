package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethodCallExpression;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.JUnitElements;
import stau.metro.metrics.psi.OwnCodeVisitor;

class NumTestAssertsClassCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        out.value(count(aClass));
    }

    /// The assertions of the class's own code, and those of its `@Nested` classes ([JUnitElements#isNested]), which
    /// are part of it. A nested class keeps its own row, with its own.
    private static int count(PsiClass aClass) {
        final Visitor visitor = new Visitor();
        aClass.accept(visitor);
        int total = visitor.assertCount;
        for (final PsiClass inner : aClass.getInnerClasses()) {
            if (JUnitElements.isNested(inner)) {
                total += count(inner);
            }
        }
        return total;
    }

    private static class Visitor extends OwnCodeVisitor {

        private int assertCount = 0;

        @Override
        public void visitMethodCallExpression(@NotNull PsiMethodCallExpression expression) {
            super.visitMethodCallExpression(expression);
            if (JUnitElements.isAssertCall(expression)) {
                assertCount++;
            }
        }
    }
}
