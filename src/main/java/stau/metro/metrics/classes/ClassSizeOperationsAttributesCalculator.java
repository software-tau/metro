package stau.metro.metrics.classes;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;

class ClassSizeOperationsAttributesCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        out.value(ClassMembers.memberMethods(aClass).size() + ClassMembers.attributeFields(aClass).size());
    }
}
