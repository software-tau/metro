package stau.metro.metrics.aggregate;

import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.psi.LineCounts;

/**
 * The lines of the comments of every file, of any language, per package, module or project. Every file gives its
 * package or module a row; the project always has its row.
 */
public final class CommentLinesCalculator extends RowCountAccumulator {

    public CommentLinesCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitFile(@NotNull PsiFile file) {
                counts.addRows(file);
                super.visitFile(file);
            }

            @Override
            public void visitElement(@NotNull PsiElement element) {
                super.visitElement(element);
                if (element instanceof PsiComment) {
                    counts.add(element, LineCounts.countLines(element));
                }
            }
        };
    }
}
