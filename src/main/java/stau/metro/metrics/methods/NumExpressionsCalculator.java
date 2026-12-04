package stau.metro.metrics.methods;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ConstantExpressions;
import stau.metro.metrics.psi.JavaWalkingVisitor;
import stau.metro.metrics.psi.MethodTraits;

/// The expressions of the method, sub-expressions, lambdas and local and anonymous classes included. An expression
/// that is a compile-time constant counts once, whatever it is made of. The name of a called method, a reference to a
/// class or package (a qualifier) and the arguments of annotations do not count.
class NumExpressionsCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        final Visitor visitor = new Visitor();
        method.accept(visitor);
        out.value(visitor.expressions);
    }

    private static final class Visitor extends JavaWalkingVisitor {

        private int expressions = 0;

        @Override
        public void visitAnnotation(@NotNull PsiAnnotation annotation) {
            // its arguments are not expressions of the method
        }

        @Override
        public void visitExpression(@NotNull PsiExpression expression) {
            ProgressManager.checkCanceled();
            if (isNotValue(expression)) {
                super.visitExpression(expression);
                return;
            }
            expressions++;
            if (!ConstantExpressions.isEvaluatedAtCompileTime(expression)) {
                super.visitExpression(expression);
            }
        }

        // the name of a called method, or a class or package named as a qualifier
        private static boolean isNotValue(@NotNull PsiExpression expression) {
            if (!(expression instanceof PsiReferenceExpression reference)) {
                return false;
            }
            if (reference.getParent() instanceof PsiMethodCallExpression call
                    && call.getMethodExpression() == reference) {
                return true;
            }
            final PsiElement target = reference.resolve();
            return target instanceof PsiClass || target instanceof PsiPackage;
        }
    }
}
