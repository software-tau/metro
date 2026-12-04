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
 * module a row; the project always has its row. The methods are those with a method row
 * ({@link stau.metro.run.FileElements#methods()}): a method declared inside another method, in an anonymous or a local
 * class, is part of it and does not count, as for the average and the total cyclomatic complexity.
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
                // not into the body: a method declared there is part of this one
                if (counted.test(method)) {
                    counts.add(method, 1);
                }
            }
        };
    }
}
