package stau.metro.metrics.methods;

import com.intellij.psi.*;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.metrics.psi.PsiTreeWalk;

/// A decision is reducible when its branch calls nothing: a method, a constructor (not of an array) or a method
/// reference (not an array constructor). The condition does not count as part of the branch, except that the
/// operands of `&&` and `||` after the first are the branch of the chain.
class DesignComplexityCalculator extends AbstractComplexityCalculator {

    @Override
    public boolean isReducible(final PsiElement element) {
        return switch (element) {
            case PsiIfStatement statement -> !calls(statement.getThenBranch()) && !calls(statement.getElseBranch());
            case PsiLoopStatement loop -> !calls(loop.getBody());
            case PsiConditionalExpression conditional ->
                    !calls(conditional.getThenExpression()) && !calls(conditional.getElseExpression());
            case PsiCatchSection section -> !calls(section.getCatchBlock());
            case PsiPolyadicExpression chain -> {
                final PsiExpression[] operands = chain.getOperands();
                for (int i = 1; i < operands.length; i++) {
                    if (calls(operands[i])) {
                        yield false;
                    }
                }
                yield true;
            }
            case PsiSwitchLabeledRuleStatement rule -> !calls(rule.getBody(), true);
            case PsiSwitchLabelStatement label -> {
                for (PsiStatement next = PsiTreeUtil.getNextSiblingOfType(label, PsiStatement.class);
                     next != null && !(next instanceof PsiSwitchLabelStatement);
                     next = PsiTreeUtil.getNextSiblingOfType(next, PsiStatement.class)) {
                    if (calls(next, true)) {
                        yield false;
                    }
                }
                yield true;
            }
            default -> true;
        };
    }

    private static boolean calls(final PsiElement element) {
        return calls(element, false);
    }

    // With `skipConditions`, the conditions of the `if` statements and loops inside the element are the business of
    // those decisions, not of the branch that holds them. A walk without recursion, so that a deep tree (a chain of
    // thousands of calls) does not overflow the stack; it stops at the first call.
    private static boolean calls(final PsiElement element, final boolean skipConditions) {
        if (element == null) {
            return false;
        }
        final boolean[] found = {false};
        PsiTreeWalk.walk(element, new PsiTreeWalk.Walker() {
            @Override
            public boolean enter(final @NotNull PsiElement part) {
                if (found[0] || skipConditions && part != element && isOutsideBranches(part)) {
                    return false;
                }
                switch (part) {
                    case PsiMethodCallExpression ignored -> found[0] = true;
                    case PsiNewExpression expression -> found[0] = !expression.isArrayCreation();
                    case PsiMethodReferenceExpression expression -> found[0] = !isArrayConstructor(expression);
                    default -> {
                    }
                }
                return !found[0];
            }
        });
        return found[0];
    }

    // A part of an if statement or a loop other than its branches or its body: its condition, say
    private static boolean isOutsideBranches(final PsiElement part) {
        return switch (part.getParent()) {
            case PsiIfStatement statement -> part != statement.getThenBranch() && part != statement.getElseBranch();
            case PsiWhileStatement statement -> part != statement.getBody();
            case PsiDoWhileStatement statement -> part != statement.getBody();
            case PsiForStatement statement -> part != statement.getBody();
            case PsiForeachStatement statement -> part != statement.getBody();
            case null, default -> false;
        };
    }

    // The constructor of an array (`int[]::new`) calls nothing
    private static boolean isArrayConstructor(final PsiMethodReferenceExpression expression) {
        return expression.isConstructor() && expression.getQualifier() instanceof PsiTypeElement type
                && type.getType() instanceof PsiArrayType;
    }
}
