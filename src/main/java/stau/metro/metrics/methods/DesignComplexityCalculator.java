package stau.metro.metrics.methods;

import com.intellij.psi.*;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;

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
    // those decisions, not of the branch that holds them
    private static boolean calls(final PsiElement element, final boolean skipConditions) {
        if (element == null) {
            return false;
        }
        final boolean[] found = {false};
        element.accept(new JavaRecursiveElementVisitor() {
            private void walk(final PsiElement part) {
                if (part != null && !found[0]) {
                    part.accept(this);
                }
            }

            @Override
            public void visitIfStatement(final @NotNull PsiIfStatement statement) {
                if (skipConditions) {
                    walk(statement.getThenBranch());
                    walk(statement.getElseBranch());
                } else {
                    super.visitIfStatement(statement);
                }
            }

            @Override
            public void visitWhileStatement(final @NotNull PsiWhileStatement statement) {
                if (skipConditions) {
                    walk(statement.getBody());
                } else {
                    super.visitWhileStatement(statement);
                }
            }

            @Override
            public void visitDoWhileStatement(final @NotNull PsiDoWhileStatement statement) {
                if (skipConditions) {
                    walk(statement.getBody());
                } else {
                    super.visitDoWhileStatement(statement);
                }
            }

            @Override
            public void visitForStatement(final @NotNull PsiForStatement statement) {
                if (skipConditions) {
                    walk(statement.getBody());
                } else {
                    super.visitForStatement(statement);
                }
            }

            @Override
            public void visitForeachStatement(final @NotNull PsiForeachStatement statement) {
                if (skipConditions) {
                    walk(statement.getBody());
                } else {
                    super.visitForeachStatement(statement);
                }
            }

            @Override
            public void visitMethodCallExpression(final @NotNull PsiMethodCallExpression expression) {
                found[0] = true;
            }

            @Override
            public void visitNewExpression(final @NotNull PsiNewExpression expression) {
                if (expression.isArrayCreation()) {
                    super.visitNewExpression(expression);
                } else {
                    found[0] = true;
                }
            }

            @Override
            public void visitMethodReferenceExpression(final @NotNull PsiMethodReferenceExpression expression) {
                if (expression.isConstructor() && expression.getQualifier() instanceof PsiTypeElement type
                        && type.getType() instanceof PsiArrayType) {
                    super.visitMethodReferenceExpression(expression);
                } else {
                    found[0] = true;
                }
            }
        });
        return found[0];
    }
}
