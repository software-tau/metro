package stau.metro.metrics.aggregate;

import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.complexity.CyclomaticComplexity;
import stau.metro.metrics.psi.MethodTraits;

/**
 * The average cyclomatic complexity of the non-abstract methods per package, module or project. A row exists from its
 * first method counted; the project always has its row. It does not descend into the methods of classes declared
 * inside a method.
 */
public final class AverageCyclomaticComplexityCalculator extends RowRatioAccumulator {

    public AverageCyclomaticComplexityCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new JavaRecursiveElementWalkingVisitor() {
            @Override
            public void visitMethod(@NotNull PsiMethod method) {
                if (MethodTraits.isAbstract(method)) {
                    return;
                }
                ratios.addRows(method);
                ratios.addNumerator(method, CyclomaticComplexity.calculate(method));
                ratios.addDenominator(method, 1);
            }
        };
    }
}
