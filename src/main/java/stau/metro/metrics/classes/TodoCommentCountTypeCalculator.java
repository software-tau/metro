package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.CurrentFileCache;

import java.util.function.Predicate;

/// Measures the classes or the interfaces that the filter accepts; the class and the interface metrics share it. A
/// TODO item counts in the innermost class with a row ([ClassTraits#hasRow]) that holds it: those of a nested class or
/// interface count in it and not again in the class around it, while those of an anonymous or a local class, of a
/// class inside one of them and of an annotation type count in the class that holds them. The rows add every item
/// that is inside a class once.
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
        out.value(context.get(CurrentFileCache.INPUT)
                .ownTodoItemsCount(aClass, element -> element instanceof PsiClass c && ClassTraits.hasRow(c)));
    }
}
