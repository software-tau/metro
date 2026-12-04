package stau.metro.metrics.aggregate;

import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;

import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * The methods that {@code counted} accepts, per package, module or project. Every Java file gives its package or
 * module a row; the project always has its row. The methods are those with a method row
 * ({@link stau.metro.run.FileElements#methods()}): a method declared inside another method, in an anonymous or a local
 * class, is part of it and does not count, as for the average and the total cyclomatic complexity.
 */
public final class MethodCountCalculator extends RowCountAccumulator {

    private final ToIntFunction<PsiMethod> amount;

    public MethodCountCalculator(Metric metric, Predicate<PsiMethod> counted) {
        this(metric, (ToIntFunction<PsiMethod>) method -> counted.test(method) ? 1 : 0);
    }

    private MethodCountCalculator(Metric metric, ToIntFunction<PsiMethod> amount) {
        super(metric);
        this.amount = amount;
    }

    /// A calculator in which each method counts {@code amount} times, 0 for a method that does not count.
    public static MethodCountCalculator weighted(Metric metric, ToIntFunction<PsiMethod> amount) {
        return new MethodCountCalculator(metric, amount);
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
            public void visitMethod(@NotNull PsiMethod method) {
                // not into the body: a method declared there is part of this one
                final int times = amount.applyAsInt(method);
                if (times > 0) {
                    counts.add(method, times);
                }
            }
        };
    }
}
