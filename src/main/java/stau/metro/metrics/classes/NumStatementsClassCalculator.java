package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiBlockStatement;
import com.intellij.psi.PsiEmptyStatement;
import com.intellij.psi.PsiStatement;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.OwnCodeVisitor;

/// The statements of the class's own code: its methods, initializer blocks and lambdas, and the code of its anonymous
/// and local classes (enum constant bodies too). Empty statements and block braces do not count.
class NumStatementsClassCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        final Visitor visitor = new Visitor();
        aClass.accept(visitor);
        out.value(visitor.numStatements);
    }

    private static class Visitor extends OwnCodeVisitor {

        private int numStatements = 0;

        @Override
        public void visitStatement(@NotNull PsiStatement statement) {
            super.visitStatement(statement);
            if (!(statement instanceof PsiEmptyStatement) && !(statement instanceof PsiBlockStatement)) {
                numStatements++;
            }
        }
    }
}
