package stau.metro.metrics.interfaces;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypes;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassTraits;

class NumCommandsInterfaceCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredInterface(aClass)) {
            return;
        }
        int numCommands = 0;
        for (final PsiMethod method : aClass.getMethods()) {
            final PsiType returnType = method.getReturnType();
            if (PsiTypes.voidType().equals(returnType)) {
                numCommands++;
            }
        }
        out.value(numCommands);
    }
}
