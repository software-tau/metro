package stau.metro.metrics.aggregate;

import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.javadoc.PsiDocComment;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.psi.LineCounts;

/**
 * The lines of the Javadoc comments per package, module or project. Every Java file gives its package or module a
 * row; the project always has its row.
 */
public final class JavadocLinesCalculator extends RowCountAccumulator {

    public JavadocLinesCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new JavaRecursiveElementWalkingVisitor() {
            @Override
            public void visitJavaFile(@NotNull PsiJavaFile file) {
                counts.addRows(file);
                super.visitJavaFile(file);
            }

            @Override
            public void visitDocComment(@NotNull PsiDocComment comment) {
                super.visitDocComment(comment);
                counts.add(comment, LineCounts.countLines(comment));
            }
        };
    }
}
