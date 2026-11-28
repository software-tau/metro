package stau.metro.metrics.aggregate;

import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.psi.LineCounts;
import stau.metro.metrics.psi.TestSources;

/// The lines of test code over the lines of test and production code, per package, module or project.
public final class TestRatioCalculator extends RowRatioAccumulator {

    public TestRatioCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new PsiElementVisitor() {
            @Override
            public void visitFile(@NotNull PsiFile file) {
                ratios.addRows(file);
                if (TestSources.isTestCode(file)) {
                    final int lines = LineCounts.countLines(file);
                    ratios.addNumerator(file, lines);
                    ratios.addDenominator(file, lines);
                } else if (TestSources.isProductionCode(file)) {
                    ratios.addDenominator(file, LineCounts.countLines(file));
                }
            }
        };
    }
}
