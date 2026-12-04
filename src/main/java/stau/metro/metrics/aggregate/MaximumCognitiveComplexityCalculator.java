package stau.metro.metrics.aggregate;

import com.intellij.psi.JavaRecursiveElementVisitor;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.complexity.CognitiveComplexity;
import stau.metro.metrics.psi.MethodTraits;

/**
 * The highest cognitive complexity of a non-abstract method per package, module or project, over the same methods as
 * {@link TotalCognitiveComplexityCalculator}. A row exists from its first method counted; the project always has its
 * row. It does not descend into the methods of classes declared inside a method.
 */
public final class MaximumCognitiveComplexityCalculator extends RowMaximumAccumulator {

    public MaximumCognitiveComplexityCalculator(Metric metric) {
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
                maxima.addRows(method);
                // the body, not the method, as the metric of the method does
                maxima.offer(method, CognitiveComplexity.calculate(method.getBody()));
            }
        };
    }
}
