package stau.metro.metrics.methods;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;

/// A decision is reducible when its branch calls nothing: a method, a constructor (not of an array) or a method
/// reference (not an array constructor). The condition does not count as part of the branch, except that the
/// operands of `&&` and `||` after the first are the branch of the chain. The conditions of the decisions inside a
/// branch are part of it, in a `case` as in an `if`.
class DesignComplexityCalculator extends AbstractComplexityCalculator {

    @Override
    protected boolean isReducible(final @NotNull PsiElement decision, final @NotNull Holders calls) {
        return switch (decision) {
            case PsiIfStatement statement ->
                    !calls.contain(statement.getThenBranch()) && !calls.contain(statement.getElseBranch());
            case PsiLoopStatement loop -> !calls.contain(loop.getBody());
            case PsiConditionalExpression conditional ->
                    !calls.contain(conditional.getThenExpression()) && !calls.contain(conditional.getElseExpression());
            case PsiCatchSection section -> !calls.contain(section.getCatchBlock());
            case PsiPolyadicExpression chain -> {
                final PsiExpression[] operands = chain.getOperands();
                for (int i = 1; i < operands.length; i++) {
                    if (calls.contain(operands[i])) {
                        yield false;
                    }
                }
                yield true;
            }
            case PsiSwitchLabeledRuleStatement rule -> !calls.contain(rule.getBody());
            case PsiSwitchLabelStatement label -> !calls.containBranchOf(label);
            default -> true;
        };
    }

    @Override
    protected boolean keepsDecisions(final @NotNull PsiElement element) {
        return switch (element) {
            case PsiMethodCallExpression ignored -> true;
            case PsiNewExpression expression -> !expression.isArrayCreation();
            case PsiMethodReferenceExpression expression -> !isArrayConstructor(expression);
            default -> false;
        };
    }

    // The constructor of an array (`int[]::new`) calls nothing
    private static boolean isArrayConstructor(final PsiMethodReferenceExpression expression) {
        return expression.isConstructor() && expression.getQualifier() instanceof PsiTypeElement type
                && type.getType() instanceof PsiArrayType;
    }
}
