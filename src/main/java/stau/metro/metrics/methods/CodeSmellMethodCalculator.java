package stau.metro.metrics.methods;

import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.CodeSmells;
import stau.metro.metrics.psi.MethodTraits;

import java.util.function.ToIntFunction;

/// The count that `count` reads from the type tests and the `catch` blocks of the code of each method that is not
/// abstract ([CodeSmells]): its lambdas, anonymous and local classes included. The walk is shared by the four metrics.
final class CodeSmellMethodCalculator implements MethodMeasure {

    private final ToIntFunction<CodeSmells> count;

    CodeSmellMethodCalculator(@NotNull ToIntFunction<CodeSmells> count) {
        this.count = count;
    }

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        out.value(count.applyAsInt(CodeSmells.ofMethod(method, context)));
    }
}
