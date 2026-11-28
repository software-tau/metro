package stau.metro.metrics.methods;

import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.MethodTraits;

class QCPMaintainabilityCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        final QCPCounts counts = QCPCounts.of(method, context);
        out.value((3 * counts.halsteadLength()) + counts.executableStatements() + counts.controlStatements() +
                counts.maxNestingDepth() + (2 * counts.cyclomaticComplexity()) + counts.branchStatements());
    }
}
