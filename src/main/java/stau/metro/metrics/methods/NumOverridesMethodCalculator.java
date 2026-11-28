package stau.metro.metrics.methods;

import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import com.intellij.psi.PsiAnonymousClass;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiModifier;
import stau.metro.metrics.dependency.InheritorMap;
import stau.metro.metrics.psi.MethodTraits;

class NumOverridesMethodCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method) || method.isConstructor()
                || method.hasModifierProperty(PsiModifier.STATIC)
                || method.hasModifierProperty(PsiModifier.FINAL)
                || method.hasModifierProperty(PsiModifier.PRIVATE)) {
            return;
        }
        final PsiClass containingClass = method.getContainingClass();
        if (containingClass == null || containingClass instanceof PsiAnonymousClass
                || containingClass.hasModifierProperty(PsiModifier.FINAL)) {
            return;
        }
        out.value(context.get(InheritorMap.INPUT).getOverridingMethods(method).size());
    }
}
