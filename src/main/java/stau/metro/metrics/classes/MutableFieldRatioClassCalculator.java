package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.MutableFields;

/// The instance fields of the class that are not `final` over its instance fields ([MutableFields]); a class without
/// instance fields has no value, a record has its components as final ones.
class MutableFieldRatioClassCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        final MutableFields fields = MutableFields.of(aClass);
        if (fields.instanceFields() > 0) {
            out.ratio(fields.mutableInstanceFields(), fields.instanceFields());
        }
    }
}
