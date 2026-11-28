package stau.metro.metrics.filetypes;

import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.aggregate.RowCountAccumulator;

class NumFilesFileTypeCalculator extends RowCountAccumulator {

    public NumFilesFileTypeCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new Visitor();
    }

    private class Visitor extends PsiElementVisitor {

        @Override
        public void visitFile(@NotNull PsiFile file) {
            super.visitFile(file);
            counts.addRows(file);
            counts.add(file, 1);
        }
    }
}
