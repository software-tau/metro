package stau.metro.metrics.methods;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.metrics.psi.JavaWalkingVisitor;

/**
 * Counts the control statements of what it visits: if, do, continue, break, for, foreach, switch label, switch
 * statement and expression, switch rule, yield, synchronized, try and while.
 */
class ControlStatementCounter extends JavaWalkingVisitor {

    protected int controlStatements = 0;

    @Override
    public void visitIfStatement(@NotNull PsiIfStatement statement) {
        super.visitIfStatement(statement);
        controlStatements++;
    }

    @Override
    public void visitDoWhileStatement(@NotNull PsiDoWhileStatement statement) {
        super.visitDoWhileStatement(statement);
        controlStatements++;
    }

    @Override
    public void visitContinueStatement(@NotNull PsiContinueStatement statement) {
        super.visitContinueStatement(statement);
        controlStatements++;
    }

    @Override
    public void visitBreakStatement(@NotNull PsiBreakStatement statement) {
        super.visitBreakStatement(statement);
        controlStatements++;
    }

    @Override
    public void visitForStatement(@NotNull PsiForStatement statement) {
        super.visitForStatement(statement);
        controlStatements++;
    }

    @Override
    public void visitForeachStatement(@NotNull PsiForeachStatement statement) {
        super.visitForeachStatement(statement);
        controlStatements++;
    }

    @Override
    public void visitSwitchLabelStatement(@NotNull PsiSwitchLabelStatement statement) {
        super.visitSwitchLabelStatement(statement);
        controlStatements++;
    }

    @Override
    public void visitSwitchStatement(@NotNull PsiSwitchStatement statement) {
        super.visitSwitchStatement(statement);
        controlStatements++;
    }

    @Override
    public void visitSwitchExpression(@NotNull PsiSwitchExpression expression) {
        super.visitSwitchExpression(expression);
        controlStatements++;
    }

    @Override
    public void visitSwitchLabeledRuleStatement(@NotNull PsiSwitchLabeledRuleStatement statement) {
        super.visitSwitchLabeledRuleStatement(statement);
        controlStatements++;
    }

    @Override
    public void visitYieldStatement(@NotNull PsiYieldStatement statement) {
        super.visitYieldStatement(statement);
        controlStatements++;
    }

    @Override
    public void visitSynchronizedStatement(@NotNull PsiSynchronizedStatement statement) {
        super.visitSynchronizedStatement(statement);
        controlStatements++;
    }

    @Override
    public void visitTryStatement(@NotNull PsiTryStatement statement) {
        super.visitTryStatement(statement);
        controlStatements++;
    }

    @Override
    public void visitWhileStatement(@NotNull PsiWhileStatement statement) {
        super.visitWhileStatement(statement);
        controlStatements++;
    }
}
