package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiModifier;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.dependency.InheritorMap;
import stau.metro.metrics.psi.ClassTraits;

class NumberOfChildrenCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass) || aClass.isEnum()) {
            return;
        }
        out.value(getNumberOfChildren(aClass, context));
    }

    private static int getNumberOfChildren(final PsiClass aClass, RunContext context) {
        if (aClass.hasModifierProperty(PsiModifier.FINAL)) {
            return 0;
        }
        int numberOfChildren = 0;
        for (final PsiClass inheritor : context.get(InheritorMap.INPUT).getInheritors(aClass)) {
            if (inheritor.isInheritor(aClass, false)) {
                numberOfChildren++;
            }
        }
        return numberOfChildren;
    }
}
