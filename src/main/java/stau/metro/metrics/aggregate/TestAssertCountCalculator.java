package stau.metro.metrics.aggregate;

import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethodCallExpression;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.psi.JUnitElements;

/**
 * The JUnit assertion calls per package, module or project. Every Java file gives its package or module a row; the
 * project always has its row.
 */
public final class TestAssertCountCalculator extends RowCountAccumulator {

    public TestAssertCountCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new JavaRecursiveElementWalkingVisitor() {
            @Override
            public void visitJavaFile(@NotNull PsiJavaFile file) {
                counts.addRows(file);
                super.visitJavaFile(file);
            }

            @Override
            public void visitMethodCallExpression(@NotNull PsiMethodCallExpression expression) {
                super.visitMethodCallExpression(expression);
                if (JUnitElements.isAssertCall(expression)) {
                    counts.add(expression, 1);
                }
            }
        };
    }
}
