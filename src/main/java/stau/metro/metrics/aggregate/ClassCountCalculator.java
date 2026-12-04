package stau.metro.metrics.aggregate;

import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiEnumConstantInitializer;
import com.intellij.psi.PsiTypeParameter;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;

/**
 * The number of classes of a {@link ClassKind} per package, module or project. Every class counted (type parameters
 * and enum constant bodies are not) gives its package or module a row, even when it adds nothing; the project always
 * has its row.
 */
public final class ClassCountCalculator extends RowCountAccumulator {

    private final ClassKind kind;

    public ClassCountCalculator(Metric metric, ClassKind kind) {
        super(metric);
        this.kind = kind;
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new Visitor();
    }

    private class Visitor extends JavaRecursiveElementWalkingVisitor {

        @Override
        public void visitClass(@NotNull PsiClass aClass) {
            super.visitClass(aClass);
            if (aClass instanceof PsiTypeParameter || aClass instanceof PsiEnumConstantInitializer) {
                return;
            }
            counts.addRows(aClass);
            if (kind.test(aClass, context)) {
                counts.add(aClass, 1);
            }
        }
    }
}
