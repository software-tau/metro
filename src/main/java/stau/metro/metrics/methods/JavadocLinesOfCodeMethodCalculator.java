package stau.metro.metrics.methods;

import com.intellij.psi.PsiMethod;
import com.intellij.psi.javadoc.PsiDocComment;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.CommentLineCounter;
import stau.metro.metrics.psi.JavaWalkingVisitor;

class JavadocLinesOfCodeMethodCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        final CommentLineCounter counter = new CommentLineCounter(method);
        method.accept(new JavaWalkingVisitor() {
            @Override
            public void visitDocComment(@NotNull PsiDocComment comment) {
                super.visitDocComment(comment);
                counter.add(comment);
            }
        });
        out.value(counter.lines());
    }
}
