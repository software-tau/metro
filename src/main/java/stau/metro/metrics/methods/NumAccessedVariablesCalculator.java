package stau.metro.metrics.methods;

import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ForeignData;
import stau.metro.metrics.psi.MethodTraits;

/// The distinct variables that the code of the method names (Number of Accessed Variables, Lanza and Marinescu): its
/// parameters and local variables (those of its lambdas, `catch` clauses, loops, patterns and resources too) and the
/// attributes it accesses, directly or through an accessor, by the rules of [ForeignData]: own or foreign, not those
/// of the standard library that are not own, which are not data of the design (as for `method.atfd`). A constant is
/// not a variable, and a variable that is declared and never named is not accessed. Its lambdas, anonymous and local
/// classes are part of the code. The walk is the one that `method.atfd` shares ([ForeignData#accessesOfMethod]). An
/// abstract method has no value.
class NumAccessedVariablesCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        out.value(ForeignData.accessesOfMethod(method, context).variables());
    }
}
