package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassTraits;

/// The sum of the cognitive complexity of the methods of the class that are not abstract, over the same methods as
/// `WeightedMethodComplexityCalculator` and with the value of each method row.
class TotalCognitiveComplexityClassCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (ClassTraits.isMeasuredClass(aClass)) {
            out.value(ClassTotals.cognitiveComplexity(aClass, context, null));
        }
    }
}
