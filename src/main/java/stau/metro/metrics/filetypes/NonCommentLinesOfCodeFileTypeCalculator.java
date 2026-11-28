package stau.metro.metrics.filetypes;

import com.intellij.openapi.fileTypes.PlainTextFileType;
import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.aggregate.RowCountAccumulator;
import stau.metro.metrics.psi.CurrentFileCache;
import stau.metro.metrics.psi.LineCounts;

class NonCommentLinesOfCodeFileTypeCalculator extends RowCountAccumulator {

    public NonCommentLinesOfCodeFileTypeCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new PsiElementVisitor() {

            @Override
            public void visitFile(@NotNull PsiFile file) {
                if (file.getFileType() == PlainTextFileType.INSTANCE) {
                    return;
                }
                final int lineCount =
                        LineCounts.countLines(file) - context.get(CurrentFileCache.INPUT).commentOnlyLines(file);
                counts.addRows(file);
                counts.add(file, lineCount);
            }
        };
    }
}
