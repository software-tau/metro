package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypes;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;

/// The methods written in the class that return a value (constructors are not methods that return).
class NumQueriesClassCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        int numQueries = 0;
        for (final PsiMethod method : ClassMembers.declaredMethods(aClass)) {
            final PsiType returnType = method.getReturnType();
            if (returnType != null && !PsiTypes.voidType().equals(returnType)) {
                numQueries++;
            }
        }
        out.value(numQueries);
    }
}
