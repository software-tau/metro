package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.JUnitElements;
import stau.metro.metrics.psi.OwnCodeVisitor;

class NumTestMethodsClassCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        final Visitor visitor = new Visitor();
        aClass.accept(visitor);
        out.value(visitor.testMethodCount);
    }

    private static class Visitor extends OwnCodeVisitor {

        private int testMethodCount = 0;

        /// Does not enter the methods: the methods of the anonymous classes inside a method are not counted.
        @Override
        public void visitMethod(@NotNull PsiMethod method) {
            if (JUnitElements.isTestMethod(method)) {
                testMethodCount++;
            }
        }
    }
}
