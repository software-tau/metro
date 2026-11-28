package stau.metro.metrics.filetypes;

import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.aggregate.RowCountAccumulator;
import stau.metro.metrics.psi.CurrentFileCache;

class TodoCommentCountFileTypeCalculator extends RowCountAccumulator {

    public TodoCommentCountFileTypeCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new PsiElementVisitor() {

            @Override
            public void visitFile(@NotNull PsiFile file) {
                // the value comes from the per-file count: no need to walk the tree of the file
                counts.addRows(file);
                counts.add(file, context.get(CurrentFileCache.INPUT).todoItemsInFile(file));
            }
        };
    }
}
