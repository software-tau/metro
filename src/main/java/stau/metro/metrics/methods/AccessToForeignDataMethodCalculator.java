package stau.metro.metrics.methods;

import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ForeignData;
import stau.metro.metrics.psi.MethodTraits;

/// The distinct attributes of foreign classes that the code of the method reads or writes, directly or through an
/// accessor ([ForeignData]); its lambdas, anonymous and local classes included. An abstract method has no value.
class AccessToForeignDataMethodCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        out.value(ForeignData.accessesOfMethod(method, context).foreign().size());
    }
}
