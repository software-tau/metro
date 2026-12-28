package stau.metro.metrics.classes;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;

import java.util.*;

/// LCOM4: the clusters the class's methods form when two of them are linked by a shared field of the class or by
/// one calling the other (or referring to it as a method reference).
class LackOfCohesionOfMethodsClassCalculator implements ClassMeasure {

    private static final Set<String> BOILERPLATE =
            Set.of("toString", "equals", "hashCode", "finalize", "clone", "readObject", "writeObject");

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        // the references of the bodies are resolved once for this metric and TCC, LCC and LCOM-HS
        out.value(AttributeCohesionClassCalculator.of(aClass, context).linkedClusters());
    }

    /// The methods of the class that the cohesion metrics relate: those written in it that are not constructors nor
    /// boilerplate and have a body with some statement (an abstract or a native method has none).
    static List<PsiMethod> methods(@NotNull PsiClass aClass) {
        final List<PsiMethod> methods = new ArrayList<>();
        for (final PsiMethod method : ClassMembers.declaredMethods(aClass)) {
            final PsiCodeBlock body = method.getBody();
            if (!method.isConstructor() && !isBoilerplate(method)
                    && body != null && body.getStatementCount() > 0) {
                methods.add(method);
            }
        }
        return methods;
    }

    /// Whether the method has the name of one of the boilerplate ones, which the cohesion metrics leave out.
    static boolean isBoilerplate(@NotNull PsiMethod method) {
        return BOILERPLATE.contains(method.getName());
    }
}
