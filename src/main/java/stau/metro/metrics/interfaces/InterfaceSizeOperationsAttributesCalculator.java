package stau.metro.metrics.interfaces;

import com.intellij.psi.PsiClass;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;

class InterfaceSizeOperationsAttributesCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredInterface(aClass)) {
            return;
        }
        out.value(ClassMembers.memberMethods(aClass).size() + aClass.getFields().length);
    }
}
