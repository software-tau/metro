package stau.metro.metrics.complexity;

import com.intellij.psi.*;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.PartCollector;
import stau.metro.core.PartKind;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ControlFlow;
import stau.metro.metrics.psi.CurrentFileCache;
import stau.metro.metrics.psi.PsiTreeWalk;

import java.util.Arrays;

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
/// Some decisions make the values differ from those of SonarQube's analyzer of Java, and its limits do not carry over
/// as they are. They are deliberate, tested and described in the help of the metric:
///
/// - **The condition of an `if` nests.** It is inside the structure, one level deeper, as the headers of the loops and
///   the selector of a `switch` are here and there; SonarQube nests only the branches of an `if`. A `?:` in the
///   condition, also inside a lambda, scores one more: `if (a ? b : c)` is 3 here and 2 in SonarQube.
/// - **Recursion counts**, once per method however many recursive calls it has, as in the specification, but only the
///   direct one, not a cycle through other methods. SonarQube counts none: `fib`, a `?:` with two recursive calls, is
///   2 here and 1 there.
/// - **Parentheses separate sequences** of logical operators, and SonarQube reads through them: `a && (b && c)` is 2
///   here and 1 there, and `a || (b && c) || d` is 2 here and 3 there.
///
/// It reads PSI, so it runs inside a read action.
public final class CognitiveComplexity {

    private CognitiveComplexity() {
    }

    /// The cognitive complexity of the element; `null` gives 0. Passing a method rather than its body nests every
    /// increment one level deeper, as for the methods of local and anonymous classes.
    public static int calculate(@Nullable PsiElement element) {
        return calculate(element, null);
    }

    /// The same value, telling the collector, if there is one, each part of it as it is counted.
    public static int calculate(@Nullable PsiElement element, @Nullable PartCollector parts) {
        if (element == null) {
            return 0;
        }
        final ComplexityWalker walker =
                new ComplexityWalker(element, PsiTreeUtil.getParentOfType(element, PsiMethod.class, false), parts);
        PsiTreeWalk.walk(element, walker);
        return walker.complexity;
    }

    /// The cognitive complexity of the body of the method (0 without body), the value of its row, computed once per
    /// method while its file is in progress, for the method metric and the class and aggregate metrics that read it.
    /// The body, not the method, which would nest every increment one level deeper.
    public static int ofMethod(@NotNull PsiMethod method, @NotNull RunContext context) {
        return context.get(CurrentFileCache.INPUT).methodValue(method, Complexity.class,
                m -> new Complexity(calculate(m.getBody()))).value();
    }

    // The type of the values in the cache of the run
    record Complexity(int value) {
    }

    // Not walked into: a child of a structure that is none of its parts (the parameter of a catch, a for-each or a
    // lambda)
    private static final int SKIPPED = -1;

    // A walk without recursion, so that a deep tree (a chain of thousands of calls) does not overflow the stack. The
    // nesting level and the methods of local and anonymous classes around the element are kept as the walk enters and
    // leaves each element.
    private static final class ComplexityWalker implements PsiTreeWalk.Walker {

        private final PsiElement root;
        private final @Nullable PsiMethod method;
        private final @Nullable PartCollector parts;
        private int complexity = 0;
        private int nesting = 0;
        private boolean recursive = false;
        // how many methods of local or anonymous classes enclose the element being visited
        private int innerMethods = 0;
        // the levels of the elements the walk went into and has not left yet, so as not to work them out again
        private int[] openLevels = new int[64];
        private int open = 0;
        // the operator before the one being counted, in the chain of logical operators being counted
        private @Nullable IElementType previousOperator = null;

        ComplexityWalker(final PsiElement root, final @Nullable PsiMethod method, final @Nullable PartCollector parts) {
            this.root = root;
            this.method = method;
            this.parts = parts;
        }

        // The only place that counts, so that the parts told are the value
        private void add(final PsiElement element, final PartKind kind, final int levels) {
            complexity += 1 + levels;
            if (parts != null) {
                parts.add(element, kind, 1 + levels, levels);
            }
        }

        // The levels the element adds to itself and to everything under it, or SKIPPED; the root adds none, as it
        // is not a part of a structure here
        private int levels(final PsiElement element) {
            return element == root ? 0 : partLevels(element.getParent(), element);
        }

        @Override
        public boolean enter(@NotNull PsiElement element) {
            // a token, a space or a comment adds nothing and holds no code
            if (element instanceof PsiJavaToken || element instanceof PsiWhiteSpace || element instanceof PsiComment) {
                return false;
            }
            final int levels = levels(element);
            if (levels == SKIPPED) {
                return false;
            }
            if (open == openLevels.length) {
                openLevels = Arrays.copyOf(openLevels, open * 2);
            }
            openLevels[open++] = levels;
            nesting += levels;
            innerMethods += innerMethod(element);
            switch (element) {
                case PsiIfStatement statement -> {
                    // an else if adds 1, and its branches are at the level of the first if of the chain
                    if (ControlFlow.isElseIf(statement)) {
                        add(statement, PartKind.ELSE_IF, 0);
                    } else {
                        add(statement, PartKind.IF, nesting);
                    }
                    final PsiStatement elseBranch = statement.getElseBranch();
                    if (elseBranch != null && !(elseBranch instanceof PsiIfStatement)) {
                        add(parts == null ? elseBranch : elseOf(statement, elseBranch), PartKind.ELSE, 0);
                    }
                }
                case PsiForStatement ignored -> add(element, PartKind.LOOP, nesting);
                case PsiForeachStatement ignored -> add(element, PartKind.LOOP, nesting);
                case PsiWhileStatement ignored -> add(element, PartKind.LOOP, nesting);
                case PsiDoWhileStatement ignored -> add(element, PartKind.LOOP, nesting);
                case PsiSwitchStatement ignored -> add(element, PartKind.SWITCH, nesting);
                case PsiSwitchExpression ignored -> add(element, PartKind.SWITCH, nesting);
                case PsiCatchSection ignored -> add(element, PartKind.CATCH, nesting);
                case PsiConditionalExpression ignored -> add(element, PartKind.CONDITIONAL, nesting);
                case PsiBreakStatement statement -> {
                    if (statement.getLabelIdentifier() != null) {
                        add(statement, PartKind.LABELED_JUMP, 0);
                    }
                }
                case PsiContinueStatement statement -> {
                    if (statement.getLabelIdentifier() != null) {
                        add(statement, PartKind.LABELED_JUMP, 0);
                    }
                }
                case PsiPolyadicExpression expression -> {
                    // the operands that are chains themselves are part of the sequence of the outermost chain
                    if (isLogicalChain(expression) && !isLogicalChain(expression.getParent())) {
                        previousOperator = null;
                        addSequences(expression);
                    }
                }
                case PsiMethodCallExpression expression -> {
                    if (!recursive && innerMethods == 0 && method != null
                            && method.getName().equals(expression.getMethodExpression().getReferenceName())
                            && method.equals(expression.resolveMethod())) {
                        recursive = true;
                        add(expression, PartKind.RECURSION, 0);
                    }
                }
                default -> {
                }
            }
            return true;
        }

        @Override
        public void leave(@NotNull PsiElement element) {
            nesting -= openLevels[--open];
            innerMethods -= innerMethod(element);
        }

        // The operators of the chain in reading order, operands that are chains without parentheses included: 1 for
        // each that differs from the one before
        private void addSequences(final PsiExpression expression) {
            if (!isLogicalChain(expression)) {
                return;
            }
            final PsiPolyadicExpression chain = (PsiPolyadicExpression) expression;
            final IElementType operation = chain.getOperationTokenType();
            final PsiExpression[] operands = chain.getOperands();
            for (int i = 0; i < operands.length; i++) {
                if (i > 0 && operation != previousOperator) {
                    previousOperator = operation;
                    add(parts == null ? chain : operatorBefore(chain, operands[i]), PartKind.OPERATOR_SERIES, 0);
                }
                addSequences(operands[i]);
            }
        }

        private int innerMethod(final PsiElement element) {
            return element instanceof PsiMethod aMethod && !aMethod.equals(method) ? 1 : 0;
        }
    }

    // The levels a child adds as a part of its parent: 1 inside the condition, header, selector, branches and bodies
    // of a structure, the body of a lambda and anything in a method; 0 for an else if, the parts of a try and the
    // child of anything else; SKIPPED for a child of a structure that is none of its parts
    private static int partLevels(final PsiElement parent, final PsiElement child) {
        return switch (parent) {
            case PsiIfStatement statement -> {
                if (child == statement.getElseBranch()) {
                    yield child instanceof PsiIfStatement ? 0 : 1;
                }
                yield nestedIfPart(child, statement.getCondition(), statement.getThenBranch());
            }
            case PsiForStatement statement -> nestedIfPart(child, statement.getInitialization(),
                    statement.getCondition(), statement.getUpdate(), statement.getBody());
            case PsiForeachStatement statement ->
                    nestedIfPart(child, statement.getIteratedValue(), statement.getBody());
            case PsiWhileStatement statement -> nestedIfPart(child, statement.getCondition(), statement.getBody());
            case PsiDoWhileStatement statement -> nestedIfPart(child, statement.getBody(), statement.getCondition());
            case PsiSwitchStatement statement -> nestedIfPart(child, statement.getExpression(), statement.getBody());
            case PsiSwitchExpression expression ->
                    nestedIfPart(child, expression.getExpression(), expression.getBody());
            case PsiTryStatement statement -> child == statement.getResourceList()
                    || child == statement.getTryBlock() || child instanceof PsiCatchSection
                    || child == statement.getFinallyBlock() ? 0 : SKIPPED;
            case PsiCatchSection section -> nestedIfPart(child, section.getCatchBlock());
            case PsiConditionalExpression expression -> nestedIfPart(child, expression.getCondition(),
                    expression.getThenExpression(), expression.getElseExpression());
            case PsiLambdaExpression expression -> nestedIfPart(child, expression.getBody());
            case PsiMethod ignored -> 1;
            case null, default -> 0;
        };
    }

    // 1 if the child is one of the parts, SKIPPED otherwise
    private static int nestedIfPart(final PsiElement child, final PsiElement... parts) {
        for (final PsiElement part : parts) {
            if (part != null && child == part) {
                return 1;
            }
        }
        return SKIPPED;
    }

    private static boolean isLogicalChain(final @Nullable PsiElement element) {
        return element instanceof PsiPolyadicExpression polyadic
                && CyclomaticComplexity.isLogical(polyadic.getOperationTokenType());
    }

    // The keyword, where the else is in the code
    private static PsiElement elseOf(final PsiIfStatement statement, final PsiStatement elseBranch) {
        final PsiKeyword keyword = statement.getElseElement();
        return keyword == null ? elseBranch : keyword;
    }

    private static PsiElement operatorBefore(final PsiPolyadicExpression chain, final PsiExpression operand) {
        final PsiJavaToken operator = chain.getTokenBeforeOperand(operand);
        return operator == null ? chain : operator;
    }
}
