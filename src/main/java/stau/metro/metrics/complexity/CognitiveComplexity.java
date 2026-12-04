package stau.metro.metrics.complexity;

import com.intellij.psi.*;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.metrics.psi.ControlFlow;

/// SonarSource's cognitive complexity of a piece of code, usually the body of a method. It starts at 0:
///
/// - each `if`, loop, `switch` (statement or expression), `catch` and `?:` adds 1 plus the nesting level, which grows
///   by one inside each of them (in their conditions, headers and selectors as well as in their branches and bodies),
///   inside a lambda and inside a method of a local or anonymous class;
/// - each `else if` and each `else` adds 1, with no extra for nesting: an `if` with its `else if` and `else` branches
///   is a single level;
/// - each sequence of like logical operators adds 1: an expression of `&&` and `||` written without parentheses
///   counts each change of operator in reading order, and a parenthesized part is an expression of its own;
/// - each labelled `break` or `continue` adds 1;
/// - a call of the method that contains the element (recursion) adds 1 once, also from inside a lambda, but not from
///   a method of a local or anonymous class, which is another method.
///
/// Two decisions make the values differ from SonarQube's, and its limits do not carry over as they are. Both are
/// deliberate, tested and described in the help of the metric:
///
/// - **Conditions nest.** The condition, header or selector of a structure is inside it, one level deeper, while in
///   the specification only the branches and bodies are. A `?:` or a lambda in the condition of an `if` scores one
///   more: in `if (a ? b : c)` the `?:` adds 2 here and 1 in SonarQube.
/// - **Recursion counts once per method**, not once per recursive call as the specification has it: a method with
///   two recursive calls, such as `fib`, adds 1 here and 2 in SonarQube.
///
/// It reads PSI, so it runs inside a read action.
public final class CognitiveComplexity {

    private CognitiveComplexity() {
    }

    /// The cognitive complexity of the element; `null` gives 0. Passing a method rather than its body nests every
    /// increment one level deeper, as for the methods of local and anonymous classes.
    public static int calculate(@Nullable PsiElement element) {
        if (element == null) {
            return 0;
        }
        final ComplexityVisitor visitor =
                new ComplexityVisitor(PsiTreeUtil.getParentOfType(element, PsiMethod.class, false));
        element.accept(visitor);
        return visitor.complexity + (visitor.recursive ? 1 : 0);
    }

    private static final class ComplexityVisitor extends JavaRecursiveElementVisitor {

        private final @Nullable PsiMethod method;
        private int complexity = 0;
        private int nesting = 0;
        private boolean recursive = false;
        // how many methods of local or anonymous classes enclose the element being visited
        private int innerMethods = 0;

        ComplexityVisitor(final @Nullable PsiMethod method) {
            this.method = method;
        }

        private void visit(final @Nullable PsiElement element) {
            if (element != null) {
                element.accept(this);
            }
        }

        private void visitNested(final @Nullable PsiElement element) {
            nesting++;
            visit(element);
            nesting--;
        }

        private void structure() {
            complexity += 1 + nesting;
        }

        @Override
        public void visitIfStatement(@NotNull PsiIfStatement statement) {
            // an else if adds 1, and its branches are at the level of the first if of the chain
            complexity += ControlFlow.isElseIf(statement) ? 1 : 1 + nesting;
            visitNested(statement.getCondition());
            visitNested(statement.getThenBranch());
            final PsiStatement elseBranch = statement.getElseBranch();
            if (elseBranch instanceof PsiIfStatement) {
                visit(elseBranch);
            } else if (elseBranch != null) {
                complexity++;
                visitNested(elseBranch);
            }
        }

        @Override
        public void visitForStatement(@NotNull PsiForStatement statement) {
            structure();
            visitNested(statement.getInitialization());
            visitNested(statement.getCondition());
            visitNested(statement.getUpdate());
            visitNested(statement.getBody());
        }

        @Override
        public void visitForeachStatement(@NotNull PsiForeachStatement statement) {
            structure();
            visitNested(statement.getIteratedValue());
            visitNested(statement.getBody());
        }

        @Override
        public void visitWhileStatement(@NotNull PsiWhileStatement statement) {
            structure();
            visitNested(statement.getCondition());
            visitNested(statement.getBody());
        }

        @Override
        public void visitDoWhileStatement(@NotNull PsiDoWhileStatement statement) {
            structure();
            visitNested(statement.getBody());
            visitNested(statement.getCondition());
        }

        @Override
        public void visitSwitchStatement(@NotNull PsiSwitchStatement statement) {
            visitSwitch(statement);
        }

        @Override
        public void visitSwitchExpression(@NotNull PsiSwitchExpression expression) {
            visitSwitch(expression);
        }

        private void visitSwitch(final PsiSwitchBlock block) {
            structure();
            visitNested(block.getExpression());
            visitNested(block.getBody());
        }

        @Override
        public void visitTryStatement(@NotNull PsiTryStatement statement) {
            visit(statement.getResourceList());
            visit(statement.getTryBlock());
            for (final PsiCatchSection section : statement.getCatchSections()) {
                structure();
                visitNested(section.getCatchBlock());
            }
            visit(statement.getFinallyBlock());
        }

        @Override
        public void visitConditionalExpression(@NotNull PsiConditionalExpression expression) {
            structure();
            visitNested(expression.getCondition());
            visitNested(expression.getThenExpression());
            visitNested(expression.getElseExpression());
        }

        @Override
        public void visitLambdaExpression(@NotNull PsiLambdaExpression expression) {
            visitNested(expression.getBody());
        }

        @Override
        public void visitMethod(@NotNull PsiMethod aMethod) {
            final int inner = aMethod.equals(method) ? 0 : 1;
            nesting++;
            innerMethods += inner;
            super.visitMethod(aMethod);
            innerMethods -= inner;
            nesting--;
        }

        @Override
        public void visitBreakStatement(@NotNull PsiBreakStatement statement) {
            if (statement.getLabelIdentifier() != null) {
                complexity++;
            }
        }

        @Override
        public void visitContinueStatement(@NotNull PsiContinueStatement statement) {
            if (statement.getLabelIdentifier() != null) {
                complexity++;
            }
        }

        @Override
        public void visitPolyadicExpression(@NotNull PsiPolyadicExpression expression) {
            // the operands that are chains themselves are part of the sequence of the outermost chain
            if (isLogicalChain(expression) && !isLogicalChain(expression.getParent())) {
                final IElementType[] previous = {null};
                complexity += countSequences(expression, previous);
            }
            super.visitPolyadicExpression(expression);
        }

        @Override
        public void visitMethodCallExpression(@NotNull PsiMethodCallExpression expression) {
            if (!recursive && innerMethods == 0 && method != null
                    && method.getName().equals(expression.getMethodExpression().getReferenceName())
                    && method.equals(expression.resolveMethod())) {
                recursive = true;
            }
            super.visitMethodCallExpression(expression);
        }
    }

    private static boolean isLogicalChain(final @Nullable PsiElement element) {
        return element instanceof PsiPolyadicExpression polyadic
                && CyclomaticComplexity.isLogical(polyadic.getOperationTokenType());
    }

    // The operators of the chain in reading order, operands that are chains without parentheses included: 1 for each
    // that differs from the one before
    private static int countSequences(final PsiExpression expression, final IElementType[] previous) {
        if (!isLogicalChain(expression)) {
            return 0;
        }
        final PsiPolyadicExpression chain = (PsiPolyadicExpression) expression;
        final IElementType operation = chain.getOperationTokenType();
        int sequences = 0;
        final PsiExpression[] operands = chain.getOperands();
        for (int i = 0; i < operands.length; i++) {
            if (i > 0 && operation != previous[0]) {
                sequences++;
                previous[0] = operation;
            }
            sequences += countSequences(operands[i], previous);
        }
        return sequences;
    }
}
