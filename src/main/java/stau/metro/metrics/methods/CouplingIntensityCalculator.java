package stau.metro.metrics.methods;

import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.MethodTraits;

/// The distinct foreign operations that the code of the method calls ([ForeignOperations]); its lambdas, anonymous
/// and local classes included. An abstract method has no value.
class CouplingIntensityCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        out.value(ForeignOperations.of(method, context).intensity());
    }
}
