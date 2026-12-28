package stau.metro.metrics.aggregate;

import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.javadoc.PsiDocComment;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.psi.CommentLineCounter;
import stau.metro.metrics.psi.JavaWalkingVisitor;

/**
 * The lines with a Javadoc comment, each one once, per package, module or project. Every Java file gives its package
 * or module a row; the project always has its row.
 */
public final class JavadocLinesCalculator extends RowCountAccumulator {

    public JavadocLinesCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new JavaWalkingVisitor() {
            private CommentLineCounter javadocLines;

            @Override
            public void visitJavaFile(@NotNull PsiJavaFile file) {
                javadocLines = new CommentLineCounter(file);
                counts.addRows(file);
                super.visitJavaFile(file);
            }

            @Override
            public void visitDocComment(@NotNull PsiDocComment comment) {
                super.visitDocComment(comment);
                counts.add(comment, javadocLines.add(comment));
            }
        };
    }
}
