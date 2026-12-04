package stau.metro.metrics.aggregate;

import com.intellij.psi.JavaRecursiveElementVisitor;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.complexity.CognitiveComplexity;
import stau.metro.metrics.psi.MethodTraits;

/**
 * The sum of the cognitive complexity of the non-abstract methods per package, module or project, as
 * {@link TotalCyclomaticComplexityCalculator} does for the cyclomatic one: the value of each method is that of the
 * method row. A row exists from its first method counted; the project always has its row. It does not descend into
 * the methods of classes declared inside a method.
 */
public final class TotalCognitiveComplexityCalculator extends RowCountAccumulator {

    public TotalCognitiveComplexityCalculator(Metric metric) {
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
                counts.addRows(method);
                // the body, not the method, as the metric of the method does
                counts.add(method, CognitiveComplexity.calculate(method.getBody()));
            }
        };
    }
}
