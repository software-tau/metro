package stau.metro.metrics.aggregate;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElementVisitor;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.JavaWalkingVisitor;
import stau.metro.metrics.psi.MutableFields;

/// The instance fields that are not `final` over the instance fields of the classes of a package, module or project
/// ([MutableFields]), as `class.mutable-field-ratio` counts them for each class: the classes with a row (neither
/// anonymous nor local, nor an interface), test classes included. Only a class with instance fields gives its package
/// or module a row; the project always has its row.
public final class MutableFieldRatioCalculator extends RowRatioAccumulator {

    public MutableFieldRatioCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new JavaWalkingVisitor() {
            @Override
            public void visitClass(@NotNull PsiClass aClass) {
                super.visitClass(aClass);
                if (!ClassTraits.isMeasuredClass(aClass)) {
                    return;
                }
                final MutableFields fields = MutableFields.of(aClass);
                if (fields.instanceFields() > 0) {
                    ratios.addRows(aClass);
                    ratios.addNumerator(aClass, fields.mutableInstanceFields());
                    ratios.addDenominator(aClass, fields.instanceFields());
                }
            }
        };
    }
}
