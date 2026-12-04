package stau.metro.metrics.aggregate;

import com.intellij.psi.JavaRecursiveElementVisitor;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.complexity.CognitiveComplexity;
import stau.metro.metrics.psi.MethodTraits;

/**
 * The average cognitive complexity of the non-abstract methods per package, module or project, as
 * {@link AverageCyclomaticComplexityCalculator} does for the cyclomatic one. A row exists from its first method
 * counted; the project always has its row. It does not descend into the methods of classes declared inside a method.
 */
public final class AverageCognitiveComplexityCalculator extends RowRatioAccumulator {

    public AverageCognitiveComplexityCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new JavaRecursiveElementVisitor() {
            @Override
            public void visitMethod(@NotNull PsiMethod method) {
                if (MethodTraits.isAbstract(method)) {
                    return;
                }
                ratios.addRows(method);
                // the body, not the method, as the metric of the method does
                ratios.addNumerator(method, CognitiveComplexity.calculate(method.getBody()));
                ratios.addDenominator(method, 1);
            }
        };
    }
}
