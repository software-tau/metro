package stau.metro.metrics.aggregate;

import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.psi.LineCounts;
import stau.metro.metrics.psi.TestSources;

/// The lines of test code over the lines of test and production code, per package, module or project. A file that is
/// neither, such as a Gradle script in the root of a module, gives its package and its module no row: they would have
/// no value.
public final class TestRatioCalculator extends RowRatioAccumulator {

    public TestRatioCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new PsiElementVisitor() {
            @Override
            public void visitFile(@NotNull PsiFile file) {
                final boolean test = TestSources.isTestCode(file);
                if (!test && !TestSources.isProductionCode(file)) {
                    return;
                }
                final int lines = LineCounts.countLines(file);
                ratios.addRows(file);
                if (test) {
                    ratios.addNumerator(file, lines);
                }
                ratios.addDenominator(file, lines);
            }
        };
    }
}
