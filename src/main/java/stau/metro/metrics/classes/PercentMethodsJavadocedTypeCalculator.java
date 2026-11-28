package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassMembers;

import java.util.function.Predicate;

/// Methods with a Javadoc comment over the methods written in the class's source.
/// Measures the classes or the interfaces that the filter accepts; the class and the interface metrics share it.
public final class PercentMethodsJavadocedTypeCalculator implements ClassMeasure {

    private final Predicate<PsiClass> measured;

    public PercentMethodsJavadocedTypeCalculator(Predicate<PsiClass> measured) {
        this.measured = measured;
    }

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!measured.test(aClass)) {
            return;
        }
        final PsiMethod[] methods = ClassMembers.declaredMethods(aClass);
        int documented = 0;
        for (final PsiMethod method : methods) {
            if (method.getDocComment() != null) {
                documented++;
            }
        }
        out.ratio(documented, methods.length);
    }
}
