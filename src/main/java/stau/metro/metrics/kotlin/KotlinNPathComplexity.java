package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtCatchClause;
import org.jetbrains.kotlin.psi.KtForExpression;
import org.jetbrains.kotlin.psi.KtIfExpression;
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression;
import org.jetbrains.kotlin.psi.KtTryExpression;
import org.jetbrains.kotlin.psi.KtWhenCondition;
import org.jetbrains.kotlin.psi.KtWhenEntry;
import org.jetbrains.kotlin.psi.KtWhenExpression;
import org.jetbrains.kotlin.psi.KtWhileExpressionBase;
import stau.metro.metrics.complexity.PathCount;

import static stau.metro.metrics.complexity.PathCount.sum;
import static stau.metro.metrics.complexity.PathCount.times;

/// The NPath complexity of a Kotlin method row, the twin of `NPathComplexity` for Java: the number of acyclic
/// execution paths through its code ([KotlinCode]), counted by [PathCount] and saturated at [PathCount#CAP]. In the
/// code of an `<init>` row, the members of the object expressions and local classes, which have rows of their own,
/// count as 1.
///
/// Expressions and statements in sequence multiply their paths. With `P(x)` the paths of `x` and `P` of a missing
/// part 1, the rules of Java apply to `if` (`P(then) + P(else) + P(c) - 1`), to `while` and `do` (`P(body) + P(c)`),
/// to `for (x in e)` (`P(body) + P(e)`), to `try` (`(P(block) + P(catch1) + ...) × P(finally)`) and to chains of
/// `&&` and `||` (the sum of the paths of the operands), and:
///
/// - `when`: `P(subject) - 1` plus, for each entry, the paths of its expression, plus `P(c) - 1` for each of its
///   conditions and `P(g)` for its guard `if g`; plus 1 when it has no `else` and is not exhaustive (a `when` with a
///   subject over an enum, a sealed type or a `Boolean` with a branch for each is; one without subject never is):
///   the path where no entry matches. So a `when` without subject is the chain of `if` and `else if` it replaces;
/// - `a ?: b`: `P(a) + P(b)`, as `||`: the right side runs only when the left one is `null`;
/// - `a?.b`: `P(a) + P(b)`, as `&&`: the selector runs only when the receiver is not `null`, so a chain of `n` safe
///   calls has `n + 1` paths;
/// - a lambda counts where it is written, as if it ran once in place, so the scope functions need no rule of their
///   own: `x?.let { ... }` adds the paths of the lambda to the path where `x` is `null`, and `x.also { ... }` has
///   those of the lambda. `!!`, `as?`, `return`, `throw`, `break` and `continue` add no path.
final class KotlinNPathComplexity {

    private static final PathCount.Rules RULES = KotlinNPathComplexity::paths;

    private KotlinNPathComplexity() {
    }

    /// The NPath complexity of the method row: the product of the paths of the roots of its code.
    static long calculate(@NotNull PsiElement method) {
        final KotlinCode code = KotlinCode.of(method);
        long paths = 1;
        for (final PsiElement root : code.roots()) {
            paths = times(paths, PathCount.count(root, RULES, code::skips));
        }
        return paths;
    }

    private static @Nullable Long paths(@NotNull PsiElement element, @NotNull PathCount.Children children) {
        return switch (element) {
            case KtIfExpression expression -> sum(children.of(expression.getCondition()) - 1,
                    children.of(expression.getThen()), children.of(expression.getElse()));
            case KtWhileExpressionBase loop ->
                    sum(children.of(loop.getCondition()) - 1, children.of(loop.getBody()), 1);
            case KtForExpression loop -> sum(children.of(loop.getLoopRange()) - 1, children.of(loop.getBody()), 1);
            case KtBinaryExpression expression when KotlinCyclomaticComplexity.isLogical(expression)
                    || KotlinCyclomaticComplexity.isElvis(expression) ->
                    sum(children.of(expression.getLeft()), children.of(expression.getRight()));
            case KtSafeQualifiedExpression expression -> sum(children.of(expression.getReceiverExpression()),
                    children.of(expression.getSelectorExpression()));
            case KtWhenEntry entry -> {
                long paths = children.of(entry.getExpression());
                for (final KtWhenCondition condition : entry.getConditions()) {
                    paths = sum(paths, children.of(condition) - 1);
                }
                yield entry.getGuard() == null ? paths : sum(paths, children.of(entry.getGuard()));
            }
            case KtWhenExpression expression -> {
                long paths = children.of(expression.getSubjectExpression()) - 1;
                boolean hasElse = false;
                for (final KtWhenEntry entry : expression.getEntries()) {
                    paths = sum(paths, children.of(entry));
                    hasElse |= entry.isElse();
                }
                yield hasElse || isExhaustive(expression) ? paths : sum(paths, 1);
            }
            case KtTryExpression expression -> {
                long paths = children.of(expression.getTryBlock());
                for (final KtCatchClause clause : expression.getCatchClauses()) {
                    paths = sum(paths, children.of(clause));
                }
                yield times(paths, children.of(expression.getFinallyBlock()));
            }
            default -> null;
        };
    }

    // Only a `when` with a subject can be exhaustive without `else`, as for the cyclomatic complexity
    private static boolean isExhaustive(KtWhenExpression expression) {
        return (expression.getSubjectExpression() != null || expression.getSubjectVariable() != null)
                && !expression.getEntries().isEmpty() && KotlinTypes.isExhaustive(expression);
    }
}
