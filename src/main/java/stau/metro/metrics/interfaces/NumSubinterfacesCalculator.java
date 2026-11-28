package stau.metro.metrics.interfaces;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.dependency.InheritorMap;
import stau.metro.metrics.psi.ClassTraits;

/// The interfaces of the scope, at any depth, that extend the interface.
class NumSubinterfacesCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredInterface(aClass)) {
            return;
        }
        int numSubinterfaces = 0;
        for (final PsiClass inheritor : context.get(InheritorMap.INPUT).getInheritors(aClass)) {
            if (inheritor.isInterface()) {
                numSubinterfaces++;
            }
        }
        out.value(numSubinterfaces);
    }
}
