package stau.metro.metrics.complexity;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ControlFlow;
import stau.metro.metrics.psi.CurrentFileCache;

import static stau.metro.metrics.complexity.PathCount.sum;
import static stau.metro.metrics.complexity.PathCount.times;

/// The NPath complexity of a Java method (Nejmeh, 1988): the number of acyclic execution paths through its body,
/// counted on the syntax tree by [PathCount], saturated at [PathCount#CAP].
///
/// Statements in sequence multiply their paths; a simple statement has the paths of its expressions, 1 without a
/// branch in them. With `P(x)` the paths of `x` and `P` of a missing part 1:
///
/// - `if (c) S else T`: `P(S) + P(T) + P(c) - 1` (without `else`, `P(T)` is 1);
/// - `while (c) S` and `do S while (c)`: `P(S) + P(c)`; `for (i; c; u) S`: `P(S) + P(c) + P(i) - 1 + P(u) - 1`;
///   `for (x : e) S`: `P(S) + P(e)`;
/// - `switch (e)`: `P(e) - 1` plus the paths of each group of statements that follow a run of labels, or of each
///   rule (`case ... ->`), the `default` one included, plus `P(g)` for each guard `when g`, plus 1 for a statement
///   that is not exhaustive (no `default`, not an enhanced switch): the path where no case matches;
/// - `try (r) B catch (...) C1 ... finally F`: `(P(r) × P(B) + P(C1) + ...) × P(F)`;
/// - `c ? a : b`: `P(c) + P(a) + P(b) - 1`; a chain of `&&` or `||`: the sum of the paths of its operands.
///
/// So a condition without `&&`, `||` or `?:` adds nothing to its statement, and each operand of a chain adds a path,
/// as in the rule of Nejmeh, which counts the operators of the condition. `break`, `continue`, `return` and `throw`
/// end no path. The code of lambdas, anonymous and local classes counts where it is written, as if it ran once in
/// place.
public final class NPathComplexity {

    private static final PathCount.Rules RULES = NPathComplexity::paths;

    private NPathComplexity() {
    }

    /// The NPath complexity of the code of the element; 1 for `null`.
    public static long calculate(@Nullable PsiElement element) {
        return PathCount.count(element, RULES, ignored -> false);
    }

    /// The NPath complexity of the body of the method (1 without body), computed once per method while its file is
    /// in progress, for the method metric and the class metric that reads it.
    public static long ofMethod(@NotNull PsiMethod method, @NotNull RunContext context) {
        return context.get(CurrentFileCache.INPUT).methodValue(method, Paths.class,
                m -> new Paths(calculate(m.getBody()))).value();
    }

    // The type of the values in the cache of the run
    private record Paths(long value) {
    }

    private static @Nullable Long paths(@NotNull PsiElement element, @NotNull PathCount.Children children) {
        return switch (element) {
            case PsiIfStatement statement -> sum(children.of(statement.getCondition()) - 1,
                    children.of(statement.getThenBranch()), children.of(statement.getElseBranch()));
            case PsiForStatement loop -> sum(children.of(loop.getCondition()) - 1, children.of(loop.getBody()), 1,
                    children.of(loop.getInitialization()) - 1, children.of(loop.getUpdate()) - 1);
            case PsiConditionalLoopStatement loop ->
                    sum(children.of(loop.getCondition()) - 1, children.of(loop.getBody()), 1);
            case PsiForeachStatement loop ->
                    sum(children.of(loop.getIteratedValue()) - 1, children.of(loop.getBody()), 1);
            case PsiConditionalExpression expression -> sum(children.of(expression.getCondition()) - 1,
                    children.of(expression.getThenExpression()), children.of(expression.getElseExpression()));
            case PsiPolyadicExpression expression when CyclomaticComplexity.isLogical(
                    expression.getOperationTokenType()) -> {
                long paths = 0;
                for (final PsiExpression operand : expression.getOperands()) {
                    paths = sum(paths, children.of(operand));
                }
                yield paths;
            }
            case PsiSwitchBlock block ->
                    sum(children.of(block.getExpression()) - 1, children.of(block.getBody()));
            case PsiCodeBlock body when body.getParent() instanceof PsiSwitchBlock block
                    && block.getBody() == body -> switchBody(body, children);
            case PsiSwitchLabeledRuleStatement rule -> sum(children.of(rule.getBody()),
                    rule.getGuardExpression() == null ? 0 : children.of(rule.getGuardExpression()));
            // the label of a group, which adds the paths of its guard to the switch (see switchBody)
            case PsiSwitchLabelStatement label -> children.of(label.getGuardExpression());
            case PsiTryStatement statement -> {
                long paths = times(children.of(statement.getResourceList()), children.of(statement.getTryBlock()));
                for (final PsiCatchSection section : statement.getCatchSections()) {
                    paths = sum(paths, children.of(section));
                }
                yield times(paths, children.of(statement.getFinallyBlock()));
            }
            default -> null;
        };
    }

    // The body of a switch: the sum of its groups and rules, of its guards, and of the path where no case matches
    private static long switchBody(PsiCodeBlock body, PathCount.Children children) {
        long paths = 0;
        long group = 0;
        boolean afterLabel = false;
        for (final PsiStatement statement : body.getStatements()) {
            if (statement instanceof PsiSwitchLabeledRuleStatement rule) {
                paths = sum(paths, children.of(rule));
            } else if (statement instanceof PsiSwitchLabelStatement label) {
                if (!afterLabel) {
                    paths = sum(paths, group);
                    group = 1;
                    afterLabel = true;
                }
                if (label.getGuardExpression() != null) {
                    paths = sum(paths, children.of(label));
                }
            } else {
                group = times(group, children.of(statement));
                afterLabel = false;
            }
        }
        paths = sum(paths, group);
        if (body.getParent() instanceof PsiSwitchStatement statement && !ControlFlow.isExhaustive(statement)) {
            paths = sum(paths, 1);
        }
        return paths;
    }
}
