package stau.metro.metrics.methods;

import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ForeignData;
import stau.metro.metrics.psi.MethodTraits;

/// The distinct own attributes that the code of the method accesses, over the distinct own and foreign ones
/// ([ForeignData#accessesOfMethod]); those of the standard library are in neither. A method that accesses none, or
/// an abstract one, has no value.
class LocalityOfAttributeAccessesCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        final ForeignData.Accesses accesses = ForeignData.accessesOfMethod(method);
        final int total = accesses.own().size() + accesses.foreign().size();
        if (total > 0) {
            out.ratio(accesses.own().size(), total);
        }
    }
}
