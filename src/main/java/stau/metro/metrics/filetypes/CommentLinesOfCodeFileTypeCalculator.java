package stau.metro.metrics.filetypes;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.aggregate.RowCountAccumulator;
import stau.metro.metrics.psi.CommentLineCounter;
import stau.metro.metrics.psi.PsiWalkingVisitor;

class CommentLinesOfCodeFileTypeCalculator extends RowCountAccumulator {

    public CommentLinesOfCodeFileTypeCalculator(Metric metric) {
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
