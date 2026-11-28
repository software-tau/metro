package stau.metro.metrics.interfaces;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.dependency.InheritorMap;
import stau.metro.metrics.psi.ClassTraits;

/// The classes of the scope, at any depth, that inherit from the interface (abstract ones and enums included).
class NumImplementationsCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredInterface(aClass)) {
            return;
        }
        int numImplementations = 0;
        for (final PsiClass inheritor : context.get(InheritorMap.INPUT).getInheritors(aClass)) {
            if (!inheritor.isInterface()) {
                numImplementations++;
            }
        }
        out.value(numImplementations);
    }
}
