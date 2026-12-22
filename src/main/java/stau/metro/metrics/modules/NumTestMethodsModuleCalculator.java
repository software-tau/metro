package stau.metro.metrics.modules;

import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.aggregate.RowCountAccumulator;
import stau.metro.metrics.psi.JUnitElements;
import stau.metro.metrics.psi.JavaWalkingVisitor;

/// The test methods per module. A file of any type gives its module a row, so a module without Java files has 0.
final class NumTestMethodsModuleCalculator extends RowCountAccumulator {

    NumTestMethodsModuleCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected boolean acceptsFile(@NotNull PsiFile file) {
        counts.addRows(file);
        return true;
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new JavaWalkingVisitor() {
            @Override
            public void visitMethod(@NotNull PsiMethod method) {
                // not into the body: a method declared there is part of this one
                final int tests = JUnitElements.testCount(method);
                if (tests > 0) {
                    counts.add(method, tests);
                }
            }
        };
    }
}
