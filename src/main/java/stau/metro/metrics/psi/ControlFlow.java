package stau.metro.metrics.psi;

import com.intellij.psi.*;
import com.intellij.psi.util.PsiUtil;
import org.jetbrains.annotations.NotNull;

/// Questions about the control flow of Java statements that the complexity metrics ask. They read PSI, so they run
/// inside a read action.
public final class ControlFlow {

    private ControlFlow() {
    }

    /// Whether the statement can complete normally, after the rules of JLS 14.22 (unreachable code aside): a jump
    /// (`return`, `throw`, `break`, `continue`, `yield`) cannot; a loop whose condition is the constant `true` only
    /// through a `break` that exits it; a block, a `synchronized` or a labelled statement through its body (and a
    /// labelled one also through a `break` of its label); an `if` with `else` through either branch; a `try` through
    /// its block or a catch, and only if its `finally` can; a `switch` through a branch that can, a `break` that
    /// exits it, or because it is not exhaustive (no `default` and not an enhanced switch). `null`, which stands
    /// for no statement, completes normally.
    public static boolean mayCompleteNormally(PsiStatement statement) {
        return switch (statement) {
            case null -> true;
            case PsiReturnStatement ignored -> false;
            case PsiThrowStatement ignored -> false;
            case PsiBreakStatement ignored -> false;
            case PsiContinueStatement ignored -> false;
            case PsiYieldStatement ignored -> false;
            case PsiBlockStatement block -> blockMayCompleteNormally(block.getCodeBlock());
            case PsiSynchronizedStatement synchronizedStatement ->
                    blockMayCompleteNormally(synchronizedStatement.getBody());
            case PsiLabeledStatement labeled ->
                    mayCompleteNormally(labeled.getStatement()) || isExitedByBreak(labeled, labeled);
            case PsiIfStatement ifStatement -> ifStatement.getElseBranch() == null
                    || mayCompleteNormally(ifStatement.getThenBranch())
                    || mayCompleteNormally(ifStatement.getElseBranch());
            case PsiWhileStatement loop -> !isConstantTrue(loop.getCondition()) || isExitedByBreak(loop, loop);
            case PsiForStatement loop -> (loop.getCondition() != null && !isConstantTrue(loop.getCondition()))
                    || isExitedByBreak(loop, loop);
            case PsiDoWhileStatement loop -> doWhileMayCompleteNormally(loop);
            case PsiTryStatement tryStatement -> tryMayCompleteNormally(tryStatement);
            case PsiSwitchStatement switchStatement -> switchMayCompleteNormally(switchStatement);
            default -> true;
        };
    }

    /// Whether the label is a `default` one: `default:`, `default ->` or `case null, default`.
    public static boolean isDefault(PsiSwitchLabelStatementBase label) {
        if (label.isDefaultCase()) {
            return true;
        }
        final PsiCaseLabelElementList elements = label.getCaseLabelElementList();
        if (elements == null) {
            return false;
        }
        for (final PsiCaseLabelElement element : elements.getElements()) {
            if (element instanceof PsiDefaultCaseLabelElement) {
                return true;
            }
        }
        return false;
    }

    /// Whether the `if` is the `else` branch of another `if` (an `else if`).
    public static boolean isElseIf(PsiIfStatement statement) {
        return statement.getParent() instanceof PsiIfStatement parent && parent.getElseBranch() == statement;
    }

    /// Whether the `break` leaves a `switch` statement, as the one that ends a case group does.
    public static boolean isSwitchBreak(PsiBreakStatement statement) {
        return statement.findExitedStatement() instanceof PsiSwitchStatement;
    }

    /// Whether the `break` leaves a `switch` statement ([#isSwitchBreak]) and no loop inside it: one with the label of
    /// the `switch` that is written in a loop of the `switch` leaves that loop too.
    public static boolean onlyLeavesASwitch(PsiBreakStatement statement) {
        final PsiStatement exited = statement.findExitedStatement();
        if (!(exited instanceof PsiSwitchStatement)) {
            return false;
        }
        for (PsiElement parent = statement.getParent(); parent != null && parent != exited;
             parent = parent.getParent()) {
            if (parent instanceof PsiLoopStatement) {
                return false;
            }
        }
        return true;
    }

    /// Whether the `break` counts as a branch statement: all do but an unlabelled one that only leaves a `switch`
    /// ([#isSwitchBreak]). One with a label counts even if the label is that of a `switch`.
    public static boolean isBranch(PsiBreakStatement statement) {
        return statement.getLabelIdentifier() != null || !isSwitchBreak(statement);
    }

    private static boolean blockMayCompleteNormally(PsiCodeBlock block) {
        if (block == null) {
            return true;
        }
        for (final PsiStatement statement : block.getStatements()) {
            if (!mayCompleteNormally(statement)) {
                return false;
            }
        }
        return true;
    }

    // The body completes, or a continue goes back to the condition; then the condition must be able to be false
    private static boolean doWhileMayCompleteNormally(PsiDoWhileStatement loop) {
        final boolean reachesCondition = mayCompleteNormally(loop.getBody()) || isContinued(loop, loop.getBody());
        return (reachesCondition && !isConstantTrue(loop.getCondition())) || isExitedByBreak(loop, loop);
    }

    private static boolean tryMayCompleteNormally(PsiTryStatement tryStatement) {
        final PsiCodeBlock finallyBlock = tryStatement.getFinallyBlock();
        if (finallyBlock != null && !blockMayCompleteNormally(finallyBlock)) {
            return false;
        }
        if (blockMayCompleteNormally(tryStatement.getTryBlock())) {
            return true;
        }
        for (final PsiCodeBlock catchBlock : tryStatement.getCatchBlocks()) {
            if (blockMayCompleteNormally(catchBlock)) {
                return true;
            }
        }
        return false;
    }

    private static boolean switchMayCompleteNormally(PsiSwitchStatement switchStatement) {
        final PsiCodeBlock body = switchStatement.getBody();
        if (body == null) {
            return true;
        }
        final PsiStatement[] statements = body.getStatements();
        if (statements.length == 0 || !isExhaustive(switchStatement, statements)
                || isExitedByBreak(switchStatement, body)) {
            return true;
        }
        if (statements[0] instanceof PsiSwitchLabeledRuleStatement) {
            for (final PsiStatement statement : statements) {
                if (statement instanceof PsiSwitchLabeledRuleStatement rule && mayCompleteNormally(rule.getBody())) {
                    return true;
                }
            }
            return false;
        }
        // old-style groups: the last group falls out of the switch, or a label follows the last statement
        final PsiStatement last = statements[statements.length - 1];
        return last instanceof PsiSwitchLabelStatement || mayCompleteNormally(last);
    }

    /// Whether the `switch` statement covers every value of its selector: it has a `default` label, or it is an
    /// enhanced one (patterns, `null`, or a selector of another type than the legacy ones), which the compiler requires
    /// to be exhaustive. A statement without body is not.
    public static boolean isExhaustive(@NotNull PsiSwitchStatement switchStatement) {
        final PsiCodeBlock body = switchStatement.getBody();
        return body != null && isExhaustive(switchStatement, body.getStatements());
    }

    // A switch with a default label, or an enhanced one (patterns, null, or a selector of another type than the
    // legacy ones), which the compiler requires to be exhaustive
    private static boolean isExhaustive(PsiSwitchStatement switchStatement, PsiStatement[] statements) {
        boolean enhanced = !isLegacySelector(switchStatement.getExpression());
        for (final PsiStatement statement : statements) {
            if (statement instanceof PsiSwitchLabelStatementBase label) {
                if (isDefault(label)) {
                    return true;
                }
                enhanced |= hasPatternOrNull(label);
            }
        }
        return enhanced;
    }

    private static boolean hasPatternOrNull(PsiSwitchLabelStatementBase label) {
        final PsiCaseLabelElementList elements = label.getCaseLabelElementList();
        if (elements == null) {
            return false;
        }
        for (final PsiCaseLabelElement element : elements.getElements()) {
            if (element instanceof PsiPattern
                    || element instanceof PsiLiteralExpression literal && PsiTypes.nullType().equals(literal.getType())) {
                return true;
            }
        }
        return false;
    }

    // char, byte, short, int, their boxes, String or an enum (JLS 14.11.1)
    private static boolean isLegacySelector(PsiExpression selector) {
        final PsiType type = selector == null ? null : selector.getType();
        if (type == null) {
            return true;
        }
        final PsiType unboxed = PsiPrimitiveType.getOptionallyUnboxedType(type);
        if (unboxed != null && (PsiTypes.charType().equals(unboxed) || PsiTypes.byteType().equals(unboxed)
                || PsiTypes.shortType().equals(unboxed) || PsiTypes.intType().equals(unboxed))) {
            return true;
        }
        if (type.equalsToText(CommonClassNames.JAVA_LANG_STRING)) {
            return true;
        }
        // A class type that does not resolve, such as an enum of a library missing from the classpath, may be a legacy
        // one: its switch is not taken as exhaustive without a default
        final PsiClass aClass = PsiUtil.resolveClassInClassTypeOnly(type);
        return aClass == null ? type instanceof PsiClassType : aClass.isEnum();
    }

    private static boolean isConstantTrue(PsiExpression condition) {
        if (condition == null) {
            return false;
        }
        final Object value = JavaPsiFacade.getInstance(condition.getProject()).getConstantEvaluationHelper()
                .computeConstantExpression(condition);
        return Boolean.TRUE.equals(value);
    }

    // Whether a break inside the element exits the statement
    private static boolean isExitedByBreak(PsiStatement statement, PsiElement inside) {
        final boolean[] found = {false};
        inside.accept(new JumpVisitor() {
            @Override
            public void visitBreakStatement(@NotNull PsiBreakStatement breakStatement) {
                final PsiStatement exited = breakStatement.findExitedStatement();
                if (exited == statement
                        || statement instanceof PsiLabeledStatement labeled && exited == labeled.getStatement()
                        && breakStatement.getLabelIdentifier() != null) {
                    found[0] = true;
                    stopWalking();
                }
            }
        });
        return found[0];
    }

    // Whether a continue inside the body goes on with the loop
    private static boolean isContinued(PsiLoopStatement loop, PsiStatement body) {
        if (body == null) {
            return false;
        }
        final boolean[] found = {false};
        body.accept(new JumpVisitor() {
            @Override
            public void visitContinueStatement(@NotNull PsiContinueStatement continueStatement) {
                if (continueStatement.findContinuedStatement() == loop) {
                    found[0] = true;
                    stopWalking();
                }
            }
        });
        return found[0];
    }

    // Walks the statements, not the classes and expressions inside them
    private abstract static class JumpVisitor extends JavaRecursiveElementWalkingVisitor {

        @Override
        public void visitClass(@NotNull PsiClass aClass) {
        }

        // the statements inside an expression (in a lambda, an anonymous class or a switch expression) cannot jump
        // out of it
        @Override
        public void visitExpression(@NotNull PsiExpression expression) {
        }
    }
}
