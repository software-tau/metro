package stau.metro.metrics.methods;

import com.intellij.psi.*;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.metrics.psi.ControlFlow;

/// A decision is reducible when it has no early exit inside: no `return`, `throw` or `continue`, and no `break` other
/// than the one that ends a `switch` group. The jumps of lambdas and local and anonymous classes are not its own.
class EssentialCyclomaticComplexityCalculator extends AbstractComplexityCalculator {

    @Override
    public boolean isReducible(final PsiElement element) {
        if (element instanceof PsiSwitchLabelStatement label) {
            // the branch of a classic group: the statements up to the next label
            for (PsiStatement next = PsiTreeUtil.getNextSiblingOfType(label, PsiStatement.class);
                 next != null && !(next instanceof PsiSwitchLabelStatement);
                 next = PsiTreeUtil.getNextSiblingOfType(next, PsiStatement.class)) {
                if (jumps(next)) {
                    return false;
                }
            }
            return true;
        }
        return !jumps(element);
    }

    private static boolean jumps(final @NotNull PsiElement element) {
        final boolean[] found = {false};
        element.accept(new JavaRecursiveElementWalkingVisitor() {
            @Override
            public void visitReturnStatement(final @NotNull PsiReturnStatement statement) {
                found[0] = true;
                stopWalking();
            }

            @Override
            public void visitThrowStatement(final @NotNull PsiThrowStatement statement) {
                found[0] = true;
                stopWalking();
            }

            @Override
            public void visitContinueStatement(final @NotNull PsiContinueStatement statement) {
                found[0] = true;
                stopWalking();
            }

            @Override
            public void visitBreakStatement(final @NotNull PsiBreakStatement statement) {
                if (!ControlFlow.isSwitchBreak(statement)) {
                    found[0] = true;
                    stopWalking();
                }
            }

            @Override
            public void visitLambdaExpression(final @NotNull PsiLambdaExpression expression) {
            }

            @Override
            public void visitClass(final @NotNull PsiClass aClass) {
            }
        });
        return found[0];
    }
}
