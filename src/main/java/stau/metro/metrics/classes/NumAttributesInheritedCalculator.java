package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiField;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;

/// The attributes of the class that a superclass declares.
class NumAttributesInheritedCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        int numInherited = 0;
        for (final PsiField field : ClassMembers.attributeFields(aClass)) {
            if (!aClass.equals(field.getContainingClass())) {
                numInherited++;
            }
        }
        out.value(numInherited);
    }
}
