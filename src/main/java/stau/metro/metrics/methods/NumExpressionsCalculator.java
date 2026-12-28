package stau.metro.metrics.methods;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ConstantExpressions;
import stau.metro.metrics.psi.CurrentFileCache;
import stau.metro.metrics.psi.JavaWalkingVisitor;
import stau.metro.metrics.psi.MethodTraits;

import java.util.HashSet;
import java.util.Set;

/// The expressions of the method, sub-expressions, lambdas and local and anonymous classes included. An expression
/// that is a compile-time constant counts once, whatever it is made of, and so does the constant that a longer one
/// starts with (`60 * 1000` in `60 * 1000 * minutes`). The name of a called method, a reference to a class or package
/// (a qualifier), the braces of an array initializer (`{1, n}`, whose elements do count), the `this` of a receiver
/// parameter and the arguments of annotations do not count.
class NumExpressionsCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        final Visitor visitor = new Visitor(
                context.get(CurrentFileCache.INPUT).constantExpressions(method.getContainingFile()));
        method.accept(visitor);
        out.value(visitor.expressions);
    }

    private static final class Visitor extends JavaWalkingVisitor {

        private final ConstantExpressions constants;
        // the parts of the constants that a longer expression starts with, which count as one expression
        private final Set<PsiExpression> partsOfConstants = new HashSet<>();
        private int expressions = 0;

        Visitor(ConstantExpressions constants) {
            this.constants = constants;
        }

        @Override
        public void visitAnnotation(@NotNull PsiAnnotation annotation) {
            // its arguments are not expressions of the method
        }

        @Override
        public void visitReceiverParameter(@NotNull PsiReceiverParameter parameter) {
            // its `this` is the name of the parameter
        }

        @Override
        public void visitExpression(@NotNull PsiExpression expression) {
            ProgressManager.checkCanceled();
            if (partsOfConstants.contains(expression)) {
                return;
            }
            if (isNotValue(expression)) {
                super.visitExpression(expression);
                return;
            }
            expressions++;
            if (constants.isConstant(expression)) {
                return;
            }
            if (expression instanceof PsiPolyadicExpression polyadicExpression
                    && partsOfConstants.addAll(constants.constantStart(polyadicExpression))) {
                expressions++;
            }
            super.visitExpression(expression);
        }

        // the name of a called method, a class or package named as a qualifier, or the braces of an array initializer
        private static boolean isNotValue(@NotNull PsiExpression expression) {
            if (expression instanceof PsiArrayInitializerExpression) {
                return true;
            }
            // a method reference is a value: `Foo::new` resolves to the class when that has no written constructor
            if (!(expression instanceof PsiReferenceExpression reference)
                    || expression instanceof PsiMethodReferenceExpression) {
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
