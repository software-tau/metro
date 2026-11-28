package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.complexity.HalsteadVisitor;
import stau.metro.metrics.psi.ClassTraits;

import java.util.function.ToDoubleFunction;

/** The Halstead measure that {@code measure} reads from each class. */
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
        // nested classes are measured on their own: the visitor does not enter them
        final HalsteadVisitor visitor = new HalsteadVisitor() {
            @Override
            public void visitClass(@NotNull PsiClass nested) {
                if (nested == aClass || ClassTraits.isUnnamed(nested)) {
                    super.visitClass(nested);
                }
            }
        };
        aClass.accept(visitor);
        out.value(measure.applyAsDouble(visitor));
    }
}
