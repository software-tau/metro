package stau.metro.metrics.aggregate;

import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.psi.CommentLineCounter;
import stau.metro.metrics.psi.PsiWalkingVisitor;

/**
 * The lines with a comment of every file, of any language, per package, module or project; a line with several
 * comments counts once. Every file gives its package or module a row; the project always has its row.
 */
public final class CommentLinesCalculator extends RowCountAccumulator {

    public CommentLinesCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new PsiWalkingVisitor() {
            private CommentLineCounter commentLines;

            @Override
            public void visitFile(@NotNull PsiFile file) {
                commentLines = new CommentLineCounter(file);
                counts.addRows(file);
                super.visitFile(file);
            }

            @Override
            public void visitElement(@NotNull PsiElement element) {
                super.visitElement(element);
                if (element instanceof PsiComment comment) {
                    counts.add(comment, commentLines.add(comment));
                }
            }
        };
    }
}
