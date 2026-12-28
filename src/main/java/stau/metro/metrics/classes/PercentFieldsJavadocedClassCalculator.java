package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiField;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;

/// Fields with a Javadoc comment over the fields written in the class's source (the implicit fields of a record's
/// components are left out).
class PercentFieldsJavadocedClassCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        int total = 0;
        int documented = 0;
        for (final PsiField field : aClass.getFields()) {
            if (!field.isPhysical()) {
                continue;
            }
            total++;
            if (ClassMembers.isDocumented(field)) {
                documented++;
            }
        }
        out.ratio(documented, total);
    }
}
