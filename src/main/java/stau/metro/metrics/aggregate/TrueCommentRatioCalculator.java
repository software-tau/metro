package stau.metro.metrics.aggregate;

import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.psi.CurrentFileCache;
import stau.metro.metrics.psi.LineCounts;

/**
 * The lines that only have a comment over the lines that hold code of every file, of any language, per package, module
 * or project: it publishes (comment lines, lines minus comment lines). A plain text file is not source and adds
 * nothing, as in {@link FileMeasure#SOURCE_LINES}, so that the second number is the source lines of code of the same
 * row. Every other file gives its package or module a row; the project always has its row.
 */
public final class TrueCommentRatioCalculator extends RowRatioAccumulator {

    public TrueCommentRatioCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected boolean acceptsFile(@NotNull PsiFile file) {
        return FileMeasure.SOURCE_LINES.hasRow(file);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new PsiElementVisitor() {
            @Override
            public void visitFile(@NotNull PsiFile file) {
                final int commentLines = context.get(CurrentFileCache.INPUT).commentOnlyLines(file);
                ratios.addRows(file);
                ratios.addNumerator(file, commentLines);
                ratios.addDenominator(file, LineCounts.countLines(file) - commentLines);
            }
        };
    }
}
