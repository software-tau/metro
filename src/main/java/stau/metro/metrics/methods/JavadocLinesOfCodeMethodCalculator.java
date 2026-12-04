package stau.metro.metrics.methods;

import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.javadoc.PsiDocComment;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.LineCounts;

class JavadocLinesOfCodeMethodCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        final Visitor visitor = new Visitor();
        method.accept(visitor);
        out.value(visitor.javadocLines);
    }

    private static class Visitor extends JavaRecursiveElementWalkingVisitor {

        private int javadocLines = 0;

        @Override
        public void visitDocComment(@NotNull PsiDocComment comment) {
            super.visitDocComment(comment);
            javadocLines += LineCounts.countLines(comment);
        }
    }
}
