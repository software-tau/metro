package stau.metro.metrics.aggregate;

import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.psi.CommentLineCounter;
import stau.metro.metrics.psi.LineCounts;
import stau.metro.metrics.psi.PsiWalkingVisitor;

/**
 * The lines with a comment, each one once, over all the lines of every file, of any language, per package, module or
 * project. Every file gives its package or module a row; the project always has its row.
 */
public final class CommentRatioCalculator extends RowRatioAccumulator {

    public CommentRatioCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new PsiWalkingVisitor() {
            private CommentLineCounter commentLines;

            @Override
            public void visitFile(@NotNull PsiFile file) {
                commentLines = new CommentLineCounter(file);
                ratios.addRows(file);
                super.visitFile(file);
                ratios.addDenominator(file, LineCounts.countLines(file));
            }

            @Override
            public void visitElement(@NotNull PsiElement element) {
                super.visitElement(element);
                if (element instanceof PsiComment comment) {
                    ratios.addNumerator(comment, commentLines.add(comment));
                }
            }
        };
    }
}
