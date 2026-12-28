package stau.metro.metrics.interfaces;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiField;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;

/// Fields with a Javadoc comment over the fields the interface declares.
class PercentFieldsJavadocedInterfaceCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredInterface(aClass)) {
            return;
        }
        final PsiField[] fields = aClass.getFields();
        int documented = 0;
        for (final PsiField field : fields) {
            if (ClassMembers.isDocumented(field)) {
                documented++;
            }
        }
        out.ratio(documented, fields.length);
    }
}
