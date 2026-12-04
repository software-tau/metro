package stau.metro.metrics.aggregate;

import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.complexity.CyclomaticComplexity;
import stau.metro.metrics.psi.MethodTraits;

/**
 * The sum of the cyclomatic complexity of the non-abstract methods per package, module or project. A row exists from
 * its first method counted; the project always has its row. It does not descend into the methods of classes declared
 * inside a method.
 */
public final class TotalCyclomaticComplexityCalculator extends RowCountAccumulator {

    public TotalCyclomaticComplexityCalculator(Metric metric) {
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
                counts.addRows(method);
                counts.add(method, CyclomaticComplexity.calculate(method));
            }
        };
    }
}
