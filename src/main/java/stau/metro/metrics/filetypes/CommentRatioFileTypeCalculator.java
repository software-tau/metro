package stau.metro.metrics.filetypes;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.aggregate.RowRatioAccumulator;
import stau.metro.metrics.psi.CommentLineCounter;
import stau.metro.metrics.psi.LineCounts;
import stau.metro.metrics.psi.PsiWalkingVisitor;

class CommentRatioFileTypeCalculator extends RowRatioAccumulator {

    public CommentRatioFileTypeCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new Visitor();
    }

    private class Visitor extends PsiWalkingVisitor {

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
    }
}
