package stau.metro.metrics.complexity;

import com.intellij.psi.*;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.TypeConversionUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.PartCollector;
import stau.metro.core.PartKind;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ControlFlow;
import stau.metro.metrics.psi.CurrentFileCache;

import java.util.function.Predicate;

/// McCabe's cyclomatic complexity of a piece of code, counted on the syntax tree: 1 plus 1 for each decision point.
/// The decisions are the `if` statements, the loops (`for`, enhanced `for`, `while`, `do`), the `?:` operator, each
/// `case` group of a `switch` (statement or expression) that is not the `default` one, each `when` guard, each
/// `catch` and each operand after the first of a chain of `&&` or `||`. Everything inside the element counts, the
/// code of lambdas, anonymous and local classes included. It reads PSI, so it runs inside a read action.
///
/// A group with an unconditional pattern and no guard, such as `case Object o`, is the `default` one of its switch.
/// So is the last group, if it has no guard, of a switch without `default` that the compiler requires to be
/// exhaustive (a switch expression, or a statement with patterns, `null` or a selector of another type than the
/// legacy ones): when no other group runs, that one does, as the `else` of the chain of `if` and `else if` that the
/// switch replaces. An exhaustive `switch` over an enum or a sealed type counts as the Kotlin `when` without `else`
/// that covers the same cases, whose last entry is the `else`.
public final class CyclomaticComplexity {

    private CyclomaticComplexity() {
    }

    /// The cyclomatic complexity of the element, with every decision point; `null` gives 1.
    public static int calculate(@Nullable PsiElement element) {
        return count(element, true, null, null);
    }

    /// The same value, telling the collector each part of it as it is counted: the 1 that any code has and, for each
    /// decision, the element that the filter of [#calculate(PsiElement, Predicate)] receives.
    public static int calculate(@Nullable PsiElement element, @NotNull PartCollector parts) {
        return count(element, true, null, parts);
    }

    /// 1 plus the branches of the element: like [#calculate(PsiElement)], but without the operands of `&&` and `||`
    /// and without the `catch` sections.
    public static int calculateBranches(@Nullable PsiElement element) {
        return count(element, false, null, null);
    }

    /// The cyclomatic complexity of the method, [#calculate(PsiElement)], computed once per method while its file is in
    /// progress, for the method metric and the metrics that read it.
    public static int ofMethod(@NotNull PsiMethod method, @NotNull RunContext context) {
        return context.get(CurrentFileCache.INPUT).methodValue(method, Complexity.class,
                m -> new Complexity(calculate(m))).value();
    }

    /// 1 plus the branches of the method, [#calculateBranches], computed once per method while its file is in progress,
    /// for the class metrics and the quality criteria profiles that read it.
    public static int branchesOfMethod(@NotNull PsiMethod method, @NotNull RunContext context) {
        return context.get(CurrentFileCache.INPUT).methodValue(method, Branches.class,
                m -> new Branches(calculateBranches(m))).value();
    }

    // The types of the values in the cache of the run
    record Complexity(int value) {
    }

    record Branches(int value) {
    }

    /// 1 plus the decision points of the element for which `filter` holds. The filter receives the element of each
    /// decision: the `PsiIfStatement`, the `PsiLoopStatement`, the `PsiConditionalExpression`, the `PsiCatchSection`,
    /// the `PsiPolyadicExpression` of a chain of `&&` or `||` (which adds all its operands but the first, or none),
    /// and, for a `case` group and again for each `when` guard in it, the last label of the group: a
    /// `PsiSwitchLabelStatement`, whose branch is the statements that follow it, or a `PsiSwitchLabeledRuleStatement`.
    public static int calculate(@Nullable PsiElement element, Predicate<PsiElement> filter) {
        return count(element, true, filter, null);
    }

    static boolean isLogical(final IElementType operation) {
        return operation == JavaTokenType.ANDAND || operation == JavaTokenType.OROR;
    }

    private static int count(@Nullable PsiElement element, boolean withChainsAndCatches,
                             @Nullable Predicate<PsiElement> filter, @Nullable PartCollector parts) {
        if (element == null) {
            return 1;
        }
        if (parts != null) {
            parts.add(element, PartKind.BASE, 1, 0);
        }
        final DecisionVisitor visitor = new DecisionVisitor(withChainsAndCatches, filter, parts);
        element.accept(visitor);
        return 1 + visitor.decisions;
    }

    private static final class DecisionVisitor extends JavaRecursiveElementWalkingVisitor {

        private final boolean withChainsAndCatches;
        private final @Nullable Predicate<PsiElement> filter;
        private final @Nullable PartCollector parts;
        private int decisions = 0;

        DecisionVisitor(final boolean withChainsAndCatches, final @Nullable Predicate<PsiElement> filter,
                        final @Nullable PartCollector parts) {
            this.withChainsAndCatches = withChainsAndCatches;
            this.filter = filter;
            this.parts = parts;
        }

        // The only place that counts, so that the parts told are the value
        private void decide(final PsiElement decision, final PartKind kind, final int count) {
            if (count > 0 && (filter == null || filter.test(decision))) {
                decisions += count;
                if (parts != null) {
                    parts.add(decision, kind, count, 0);
                }
            }
        }

        @Override
        public void visitIfStatement(@NotNull PsiIfStatement statement) {
            decide(statement, PartKind.IF, 1);
            super.visitIfStatement(statement);
        }

        @Override
        public void visitForStatement(@NotNull PsiForStatement statement) {
            decide(statement, PartKind.LOOP, 1);
            super.visitForStatement(statement);
        }

        @Override
        public void visitForeachStatement(@NotNull PsiForeachStatement statement) {
            decide(statement, PartKind.LOOP, 1);
            super.visitForeachStatement(statement);
        }

        @Override
        public void visitWhileStatement(@NotNull PsiWhileStatement statement) {
            decide(statement, PartKind.LOOP, 1);
            super.visitWhileStatement(statement);
        }

        @Override
        public void visitDoWhileStatement(@NotNull PsiDoWhileStatement statement) {
            decide(statement, PartKind.LOOP, 1);
            super.visitDoWhileStatement(statement);
        }

        @Override
        public void visitConditionalExpression(@NotNull PsiConditionalExpression expression) {
            decide(expression, PartKind.CONDITIONAL, 1);
            super.visitConditionalExpression(expression);
        }

        @Override
        public void visitCatchSection(@NotNull PsiCatchSection section) {
            if (withChainsAndCatches) {
                decide(section, PartKind.CATCH, 1);
            }
            super.visitCatchSection(section);
        }

        @Override
        public void visitPolyadicExpression(@NotNull PsiPolyadicExpression expression) {
            if (withChainsAndCatches && isLogical(expression.getOperationTokenType())) {
                decide(expression, PartKind.OPERATORS, expression.getOperands().length - 1);
            }
            super.visitPolyadicExpression(expression);
        }

        // A group is the labels that follow one another before the statements of its branch: it counts at its last
        // label, unless it is the default one of its switch
        @Override
        public void visitSwitchLabelStatement(@NotNull PsiSwitchLabelStatement statement) {
            if (!(PsiTreeUtil.getNextSiblingOfType(statement, PsiStatement.class) instanceof PsiSwitchLabelStatement)) {
                boolean isDefault = false;
                int guards = 0;
                PsiStatement label = statement;
                while (label instanceof PsiSwitchLabelStatement groupLabel) {
                    isDefault |= isDefault(groupLabel);
                    guards += groupLabel.getGuardExpression() != null ? 1 : 0;
                    label = PsiTreeUtil.getPrevSiblingOfType(label, PsiStatement.class);
                }
                countGroup(statement, isDefault || guards == 0 && isImplicitDefault(statement), guards);
            }
            super.visitSwitchLabelStatement(statement);
        }

        @Override
        public void visitSwitchLabeledRuleStatement(@NotNull PsiSwitchLabeledRuleStatement statement) {
            final int guards = statement.getGuardExpression() != null ? 1 : 0;
            countGroup(statement, isDefault(statement) || guards == 0 && isImplicitDefault(statement), guards);
            super.visitSwitchLabeledRuleStatement(statement);
        }

        private void countGroup(final PsiSwitchLabelStatementBase last, final boolean isDefault, final int guards) {
            decide(last, PartKind.CASE, isDefault ? 0 : 1);
            decide(last, PartKind.GUARD, guards);
        }
    }

    // A default label, or one with an unconditional pattern and no guard, which matches whatever no other label does:
    // the compiler accepts it only where a default label could be, and not together with one
    private static boolean isDefault(PsiSwitchLabelStatementBase label) {
        return ControlFlow.isDefault(label) || label.getGuardExpression() == null && hasUnconditionalPattern(label);
    }

    // A type pattern whose type is the one of the selector, or a supertype of it: case Object o. A record pattern is
    // never unconditional
    private static boolean hasUnconditionalPattern(PsiSwitchLabelStatementBase label) {
        final PsiCaseLabelElementList elements = label.getCaseLabelElementList();
        if (elements == null) {
            return false;
        }
        for (final PsiCaseLabelElement element : elements.getElements()) {
            if (element instanceof PsiTypeTestPattern pattern && pattern.getCheckType() != null) {
                final PsiSwitchBlock block = label.getEnclosingSwitchBlock();
                final PsiExpression selector = block == null ? null : block.getExpression();
                final PsiType selectorType = selector == null ? null : selector.getType();
                if (selectorType != null && !(selectorType instanceof PsiPrimitiveType)
                        && TypeConversionUtil.erasure(pattern.getCheckType().getType())
                        .isAssignableFrom(TypeConversionUtil.erasure(selectorType))) {
                    return true;
                }
            }
        }
        return false;
    }

    // Whether the group that ends at the label is the last one of a switch without default that the compiler requires
    // to be exhaustive: a switch expression, or a statement that ControlFlow.isExhaustive says is an enhanced one
    private static boolean isImplicitDefault(PsiSwitchLabelStatementBase last) {
        if (PsiTreeUtil.getNextSiblingOfType(last, PsiSwitchLabelStatementBase.class) != null) {
            return false;
        }
        final PsiSwitchBlock block = last.getEnclosingSwitchBlock();
        final PsiCodeBlock body = block == null ? null : block.getBody();
        if (body == null || block instanceof PsiSwitchStatement statement && !ControlFlow.isExhaustive(statement)) {
            return false;
        }
        for (final PsiStatement statement : body.getStatements()) {
            if (statement instanceof PsiSwitchLabelStatementBase label && isDefault(label)) {
                return false;
            }
        }
        return true;
    }
}
