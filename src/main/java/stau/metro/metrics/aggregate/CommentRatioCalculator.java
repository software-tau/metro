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
 * The lines of the comments over all the lines of every file, of any language, per package, module or project. Every
 * file gives its package or module a row; the project always has its row.
 */
public final class CommentRatioCalculator extends RowRatioAccumulator {

    public CommentRatioCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitFile(@NotNull PsiFile file) {
                ratios.addRows(file);
                super.visitFile(file);
                ratios.addDenominator(file, LineCounts.countLines(file));
            }

            @Override
            public void visitElement(@NotNull PsiElement element) {
                super.visitElement(element);
                if (element instanceof PsiComment) {
                    ratios.addNumerator(element, LineCounts.countLines(element));
                }
            }
        };
    }
}
