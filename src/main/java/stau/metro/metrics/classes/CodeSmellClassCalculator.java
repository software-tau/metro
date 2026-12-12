package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.CodeSmells;

import java.util.function.ToIntFunction;

/// The count that `count` reads from the type tests and the `catch` blocks of the code of the class itself
/// ([CodeSmells]): its methods, initializers and field initializers, with its anonymous and local classes, but not its
/// nested classes with a row. The walk is shared by the four metrics.
final class CodeSmellClassCalculator implements ClassMeasure {

    private final ToIntFunction<CodeSmells> count;

    CodeSmellClassCalculator(@NotNull ToIntFunction<CodeSmells> count) {
        this.count = count;
    }

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        out.value(count.applyAsInt(CodeSmells.ofClass(aClass, context)));
    }
}
