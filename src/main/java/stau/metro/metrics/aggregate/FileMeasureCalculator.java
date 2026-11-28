package stau.metro.metrics.aggregate;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.metrics.psi.CurrentFileCache;

import java.util.function.Predicate;

/**
 * A {@link FileMeasure} added up per package, module or project over the files {@code selects} accepts. Every file the
 * measure gives a row to creates the row of its package or module, selected or not; the project always has its row.
 */
public final class FileMeasureCalculator extends RowCountAccumulator {

    private final FileMeasure measure;
    private final Predicate<PsiFile> selects;

    public FileMeasureCalculator(Metric metric, FileMeasure measure, Predicate<PsiFile> selects) {
        super(metric);
        this.measure = measure;
        this.selects = selects;
    }

    /** Files of the type, or every file when the type is null. */
    public static Predicate<PsiFile> ofType(@Nullable FileType fileType) {
        return file -> fileType == null || file.getFileType() == fileType;
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new PsiElementVisitor() {
            @Override
            public void visitFile(@NotNull PsiFile file) {
                if (!measure.hasRow(file)) {
                    return;
                }
                counts.addRows(file);
                if (selects.test(file)) {
                    counts.add(file, measure.amount(file, context.get(CurrentFileCache.INPUT)));
                }
            }
        };
    }
}
