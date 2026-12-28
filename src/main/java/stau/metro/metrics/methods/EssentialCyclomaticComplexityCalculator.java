package stau.metro.metrics.methods;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.metrics.psi.ControlFlow;

/// A decision is reducible when it has no early exit inside: no `return`, `throw` or `continue`, and no `break` other
/// than the one that ends a `switch` group ([ControlFlow#onlyLeavesASwitch]). The jumps of lambdas and local and
/// anonymous classes are not its own.
class EssentialCyclomaticComplexityCalculator extends AbstractComplexityCalculator {

    @Override
    protected boolean isReducible(final @NotNull PsiElement decision, final @NotNull Holders jumps) {
        return decision instanceof PsiSwitchLabelStatement label
                ? !jumps.containBranchOf(label) : !jumps.contain(decision);
    }

    @Override
    protected boolean keepsDecisions(final @NotNull PsiElement element) {
        return element instanceof PsiReturnStatement || element instanceof PsiThrowStatement
                || element instanceof PsiContinueStatement
                || element instanceof PsiBreakStatement statement && !ControlFlow.onlyLeavesASwitch(statement);
    }

    @Override
    protected boolean isApart(final @NotNull PsiElement element) {
        return element instanceof PsiLambdaExpression || element instanceof PsiClass;
    }
}
