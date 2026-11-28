package stau.metro.metrics.classes;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.MethodTraits;

class NumOperationsAddedCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        final PsiMethod[] methods = ClassMembers.declaredMethods(aClass);
        int numAddedMethods = 0;
        for (final PsiMethod method : methods) {
            if (!method.isConstructor() && !method.hasModifierProperty(PsiModifier.ABSTRACT)
                    && (method.hasModifierProperty(PsiModifier.PRIVATE)
                    || method.hasModifierProperty(PsiModifier.STATIC)
                    || !MethodTraits.hasConcreteSuperMethod(method))) {
                numAddedMethods++;
            }
        }
        out.value(numAddedMethods);
    }
}
