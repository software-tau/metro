package stau.metro.metrics.filetypes;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.aggregate.RowCountAccumulator;
import stau.metro.metrics.psi.LineCounts;
import stau.metro.metrics.psi.PsiWalkingVisitor;

class CommentLinesOfCodeFileTypeCalculator extends RowCountAccumulator {

    public CommentLinesOfCodeFileTypeCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new PsiWalkingVisitor() {

            @Override
            public void visitFile(@NotNull PsiFile file) {
                counts.addRows(file);
                super.visitFile(file);
            }

            @Override
            public void visitElement(@NotNull PsiElement element) {
                super.visitElement(element);
                if (element instanceof PsiComment) {
                    final int lineCount = LineCounts.countLines(element);
                    counts.add(element, lineCount);
                }
            }
        };
    }
}
