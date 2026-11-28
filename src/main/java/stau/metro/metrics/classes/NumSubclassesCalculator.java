package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiModifier;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.dependency.InheritorMap;

class NumSubclassesCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass) || aClass.isEnum()) {
            return;
        }
        final int numSubclasses = aClass.hasModifierProperty(PsiModifier.FINAL)
                ? 0 : context.get(InheritorMap.INPUT).getInheritors(aClass).size();
        out.value(numSubclasses);
    }
}
