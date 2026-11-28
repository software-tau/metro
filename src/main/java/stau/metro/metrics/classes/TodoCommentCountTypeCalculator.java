package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.CurrentFileCache;

import java.util.function.Predicate;

/// Measures the classes or the interfaces that the filter accepts; the class and the interface metrics share it.
public final class TodoCommentCountTypeCalculator implements ClassMeasure {

    private final Predicate<PsiClass> measured;

    public TodoCommentCountTypeCalculator(Predicate<PsiClass> measured) {
        this.measured = measured;
    }

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!measured.test(aClass)) {
            return;
        }
        out.value(context.get(CurrentFileCache.INPUT).todoItemsCount(aClass));
    }
}
