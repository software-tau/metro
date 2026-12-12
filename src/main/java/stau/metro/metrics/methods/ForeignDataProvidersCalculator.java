package stau.metro.metrics.methods;

import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ForeignData;
import stau.metro.metrics.psi.MethodTraits;

/// The distinct classes that declare the foreign attributes that `method.atfd` counts ([ForeignData]). An abstract
/// method has no value.
class ForeignDataProvidersCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        out.value(ForeignData.accessesOfMethod(method, context).providers());
    }
}
