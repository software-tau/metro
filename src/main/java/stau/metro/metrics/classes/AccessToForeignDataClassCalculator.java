package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.ForeignData;

/// The distinct attributes of foreign classes that the code of the class reads or writes, directly or through an
/// accessor ([ForeignData]): the code of its anonymous and local classes too, not that of its nested classes.
class AccessToForeignDataClassCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (ClassTraits.isMeasuredClass(aClass)) {
            out.value(ForeignData.ofClass(aClass));
        }
    }
}
