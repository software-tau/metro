package stau.metro.metrics.methods;

import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.complexity.HalsteadVisitor;
import stau.metro.metrics.psi.MethodTraits;

import java.util.function.ToDoubleFunction;

/** The Halstead measure that {@code measure} reads from each non-abstract method. */
final class HalsteadMethodCalculator implements MethodMeasure {

    private final ToDoubleFunction<HalsteadVisitor> measure;

    public HalsteadMethodCalculator(ToDoubleFunction<HalsteadVisitor> measure) {
        this.measure = measure;
    }

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        final HalsteadVisitor visitor = new HalsteadVisitor();
        method.accept(visitor);
        out.value(measure.applyAsDouble(visitor));
    }
}
