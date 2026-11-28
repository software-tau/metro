package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.MethodTraits;

/// The member methods of the class that it inherits and that are not abstract.
class NumOperationsInheritedCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        int numInherited = 0;
        for (final PsiMethod method : ClassMembers.memberMethods(aClass)) {
            if (!aClass.equals(method.getContainingClass()) && !MethodTraits.isAbstract(method)) {
                numInherited++;
            }
        }
        out.value(numInherited);
    }
}
