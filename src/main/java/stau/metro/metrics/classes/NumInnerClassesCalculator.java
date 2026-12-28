package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassTraits;

import java.util.Arrays;

/// The classes, interfaces, enums and annotation types written in the body of the class; not those that nobody wrote,
/// such as the builder that Lombok generates.
class NumInnerClassesCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        out.value(Arrays.stream(aClass.getInnerClasses()).filter(PsiClass::isPhysical).count());
    }
}
