package stau.metro.metrics.aggregate;

import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiModifier;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.dependency.ClassReferenceCache;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.TestSources;

import java.util.function.BiPredicate;

/// The share of the classes of a package or module that no code outside it uses. Only the classes (member classes of anonymous and local ones included) outside the test
/// roots take part and give their package or module a row. The filter tells whether other code of the same kind of unit uses the class.
public final class EncapsulationRatioCalculator extends RowRatioAccumulator {

    private final BiPredicate<ClassReferenceCache, PsiClass> isUsedOutside;

    public EncapsulationRatioCalculator(Metric metric, BiPredicate<ClassReferenceCache, PsiClass> isUsedOutside) {
        super(metric);
        this.isUsedOutside = isUsedOutside;
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new JavaRecursiveElementWalkingVisitor() {
            @Override
            public void visitClass(@NotNull PsiClass aClass) {
                super.visitClass(aClass);
                if (ClassTraits.isAnonymousOrLocal(aClass) || TestSources.isTest(aClass)) {
                    return;
                }
                ratios.addRows(aClass);
                ratios.addDenominator(aClass, 1);
                if (isEncapsulated(aClass)) {
                    ratios.addNumerator(aClass, 1);
                }
            }
        };
    }

    // a class that is not public or protected cannot be named from another package or module: no search needed
    private boolean isEncapsulated(PsiClass aClass) {
        return !(aClass.hasModifierProperty(PsiModifier.PUBLIC)
                || aClass.hasModifierProperty(PsiModifier.PROTECTED))
                || !isUsedOutside.test(context.get(ClassReferenceCache.INPUT), aClass);
    }
}
