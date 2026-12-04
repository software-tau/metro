package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.complexity.FileHalstead;
import stau.metro.metrics.complexity.HalsteadVisitor;
import stau.metro.metrics.psi.ClassTraits;

import java.util.function.ToDoubleFunction;

/** The Halstead measure that {@code measure} reads from each class, from the counts shared per file. */
final class HalsteadClassCalculator implements ClassMeasure {

    private final ToDoubleFunction<HalsteadVisitor> measure;

    public HalsteadClassCalculator(ToDoubleFunction<HalsteadVisitor> measure) {
        this.measure = measure;
    }

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        out.value(measure.applyAsDouble(FileHalstead.ofClass(aClass, context)));
    }
}
