package stau.metro.metrics.methods;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.MethodTraits;

import java.util.HashSet;
import java.util.Map;

/// The distinct classes that declare the foreign operations the code of the method calls ([ForeignOperations]),
/// over the number of those operations (`method.cint`). A method that calls none, or an abstract one, has no value.
class CouplingDispersionCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        final Map<PsiElement, PsiElement> operations = ForeignOperations.of(method);
        if (!operations.isEmpty()) {
            out.ratio(new HashSet<>(operations.values()).size(), operations.size());
        }
    }
}
