package stau.metro.metrics.aggregate;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiDocCommentOwner;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.JavaWalkingVisitor;

/**
 * The share of the counted classes (neither anonymous nor local), or of the fields or methods of counted classes
 * ({@link JavadocTarget}), that have a Javadoc comment, per package, module or project. {@link Rows} says which rows
 * exist; the project always has its row.
 */
public final class PercentJavadocedCalculator extends RowRatioAccumulator {

    private final JavadocTarget target;
    private final Rows rows;

    public PercentJavadocedCalculator(Metric metric, JavadocTarget target, Rows rows) {
        super(metric);
        this.target = target;
        this.rows = rows;
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new Visitor();
    }

    private void count(PsiDocCommentOwner element, boolean documented) {
        if (rows == Rows.PER_COUNTED_ELEMENT) {
            ratios.addRows(element);
        }
        if (documented) {
            ratios.addNumerator(element, 1);
        }
        ratios.addDenominator(element, 1);
    }

    private static boolean isInCountedClass(PsiDocCommentOwner member) {
        final PsiClass containingClass = member.getContainingClass();
        return containingClass != null && !ClassTraits.isAnonymousOrLocal(containingClass);
    }

    private class Visitor extends JavaWalkingVisitor {

        @Override
        public void visitJavaFile(@NotNull PsiJavaFile file) {
            if (rows == Rows.PER_JAVA_FILE) {
                ratios.addRows(file);
            }
            super.visitJavaFile(file);
        }

        @Override
        public void visitClass(@NotNull PsiClass aClass) {
            super.visitClass(aClass);
            if (target == JavadocTarget.CLASSES && !ClassTraits.isAnonymousOrLocal(aClass)) {
                count(aClass, aClass.getDocComment() != null);
            }
        }

        @Override
        public void visitField(@NotNull PsiField field) {
            super.visitField(field);
            if (target == JavadocTarget.FIELDS && isInCountedClass(field)) {
                count(field, ClassMembers.isDocumented(field));
            }
        }

        @Override
        public void visitMethod(@NotNull PsiMethod method) {
            super.visitMethod(method);
            if (target == JavadocTarget.METHODS && isInCountedClass(method)) {
                count(method, method.getDocComment() != null);
            }
        }
    }
}
