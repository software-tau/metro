package stau.metro.metrics.aggregate;

import com.intellij.psi.JavaRecursiveElementVisitor;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;

import java.util.function.Predicate;

/**
 * The methods that {@code counted} accepts, per package, module or project. Every Java file gives its package or
 * module a row; the project always has its row.
 */
public final class MethodCountCalculator extends RowCountAccumulator {

    private final Predicate<PsiMethod> counted;

    public MethodCountCalculator(Metric metric, Predicate<PsiMethod> counted) {
        super(metric);
        this.counted = counted;
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new JavaRecursiveElementVisitor() {
            @Override
            public void visitJavaFile(@NotNull PsiJavaFile file) {
                counts.addRows(file);
                super.visitJavaFile(file);
            }

            @Override
            public void visitMethod(@NotNull PsiMethod method) {
                super.visitMethod(method);
                if (counted.test(method)) {
                    counts.add(method, 1);
                }
            }
        };
    }
}
