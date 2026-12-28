package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtCatchClause;
import org.jetbrains.kotlin.psi.KtIfExpression;
import org.jetbrains.kotlin.psi.KtLoopExpression;
import org.jetbrains.kotlin.psi.KtWhenEntry;
import org.jetbrains.kotlin.psi.KtWhenExpression;
import stau.metro.core.PartCollector;
import stau.metro.core.PartKind;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/// McCabe's cyclomatic complexity of a piece of Kotlin code, counted on the syntax tree, the twin of
/// `CyclomaticComplexity` for Java: 1 plus 1 for each decision point. The decisions are the `if` expressions, the
/// loops (`for`, `while`, `do`), each `?:`, each entry of a `when` that is not the `else` one (whatever its number of
/// conditions), each guard of a `when` entry (that of `else if g ->` too), each `catch` and each operand after the
/// first of a chain of `&&` or of `||`. `?.`, `!!`, `finally` and calls such as `forEach { }` are not decisions.
/// Everything inside the element counts, the code of lambdas, local functions and object expressions included. The
/// element is a method row, whose code is that of [KotlinCode] (the initialization of the class, for an `<init>` row),
/// or any other piece of code. The walk uses no recursion.
///
/// An exhaustive `when` without `else` (over an `enum`, a sealed type or a `Boolean`, with a branch for each) does
/// not decide its last entry: nothing else can happen there, so that entry is the `else`, and the `when` counts as
/// many decisions as the chain of `if` and `else if` with a final `else` that it replaces. That is the only question
/// asked to the Analysis API ([KotlinTypes#isExhaustiveWithoutElse]), once for each `when` with a subject and without `else`;
/// everything else is read from the tree, unresolved.
final class KotlinCyclomaticComplexity {

    private KotlinCyclomaticComplexity() {
    }

    /// The cyclomatic complexity of the element, with every decision point; `null` gives 1.
    static int calculate(@Nullable PsiElement element) {
        return count(element, true, null, null);
    }

    /// The same value, telling the collector each part of it as it is counted: the 1 that any code has and, for each
    /// decision, the element that the filter of [#calculate(PsiElement, Predicate)] receives.
    static int calculate(@Nullable PsiElement element, @NotNull PartCollector parts) {
        return count(element, true, null, parts);
    }

    /// 1 plus the branches of the element: like [#calculate(PsiElement)], but without the operands of `&&` and `||`
    /// and without the `catch` clauses.
    static int calculateBranches(@Nullable PsiElement element) {
        return count(element, false, null, null);
    }

    /// 1 plus the decision points of the element for which `filter` holds. The filter receives the element of each
    /// decision: the `KtIfExpression`, the `KtLoopExpression`, the `KtBinaryExpression` of a `?:`, the
    /// `KtCatchClause`, the outermost `KtBinaryExpression` of a chain of `&&` or of `||` (which adds all its operands
    /// but the first, or none), and, for an entry of a `when` and again for its guard, the `KtWhenEntry`.
    static int calculate(@Nullable PsiElement element, @Nullable Predicate<PsiElement> filter) {
        return count(element, true, filter, null);
    }

    /// Whether the expression is an `&&` or an `||`.
    static boolean isLogical(@NotNull KtBinaryExpression expression) {
        final IElementType operation = expression.getOperationToken();
        return operation == KtTokens.ANDAND || operation == KtTokens.OROR;
    }

    /// Whether the expression is a `?:`.
    static boolean isElvis(@NotNull KtBinaryExpression expression) {
        return expression.getOperationToken() == KtTokens.ELVIS;
    }

    /// Whether the logical expression is the outermost of its chain: `a || b || c` is `(a || b) || c`, one chain with
    /// three operands, as a Java polyadic expression. A parenthesized operand starts a chain of its own, as in Java.
    static boolean isChainTop(@NotNull KtBinaryExpression expression) {
        return !(expression.getParent() instanceof KtBinaryExpression parent
                && parent.getLeft() == expression && parent.getOperationToken() == expression.getOperationToken());
    }

    /// The binary expressions of the chain whose outermost is `top`, outermost first: the right operand of each is
    /// one of the operands after the first.
    static @NotNull List<KtBinaryExpression> chainOf(@NotNull KtBinaryExpression top) {
        final List<KtBinaryExpression> chain = new ArrayList<>();
        final IElementType operation = top.getOperationToken();
        KtBinaryExpression link = top;
        while (true) {
            chain.add(link);
            if (link.getLeft() instanceof KtBinaryExpression left && left.getOperationToken() == operation) {
                link = left;
            } else {
                return chain;
            }
        }
    }

    /// Whether the entry is the last one of an exhaustive `when` without `else`, which takes the place of the `else`.
    private static boolean isImplicitElse(@NotNull KtWhenEntry entry) {
        return entry.getParent() instanceof KtWhenExpression expression && expression.getEntries().getLast() == entry
                && KotlinTypes.isExhaustiveWithoutElse(expression);
    }

    private static int count(@Nullable PsiElement element, boolean withChainsAndCatches,
                             @Nullable Predicate<PsiElement> filter, @Nullable PartCollector parts) {
        if (element == null) {
            return 1;
        }
        if (parts != null) {
            parts.add(element, PartKind.BASE, 1, 0);
        }
        final KotlinCode code = KotlinCode.of(element);
        final DecisionVisitor visitor = new DecisionVisitor(withChainsAndCatches, filter, parts, code);
        code.accept(visitor);
        return 1 + visitor.decisions;
    }

    private static final class DecisionVisitor extends PsiRecursiveElementWalkingVisitor {

        private final boolean withChainsAndCatches;
        private final @Nullable Predicate<PsiElement> filter;
        private final @Nullable PartCollector parts;
        private final KotlinCode code;
        private int decisions = 0;

        DecisionVisitor(boolean withChainsAndCatches, @Nullable Predicate<PsiElement> filter,
                        @Nullable PartCollector parts, KotlinCode code) {
            this.withChainsAndCatches = withChainsAndCatches;
            this.filter = filter;
            this.parts = parts;
            this.code = code;
        }

        // The only place that counts, so that the parts told are the value
        private void decide(PsiElement decision, PartKind kind, int count) {
            if (count > 0 && (filter == null || filter.test(decision))) {
                decisions += count;
                if (parts != null) {
                    parts.add(decision, kind, count, 0);
                }
            }
        }

        @Override
        public void visitElement(@NotNull PsiElement element) {
            if (code.skips(element)) {
                return;
            }
            switch (element) {
                case KtIfExpression expression -> decide(expression, PartKind.IF, 1);
                case KtLoopExpression loop -> decide(loop, PartKind.LOOP, 1);
                case KtCatchClause clause -> {
                    if (withChainsAndCatches) {
                        decide(clause, PartKind.CATCH, 1);
                    }
                }
                case KtWhenEntry entry -> {
                    decide(entry, PartKind.CASE, entry.getElseKeyword() != null || isImplicitElse(entry) ? 0 : 1);
                    decide(entry, PartKind.GUARD, entry.getGuard() != null ? 1 : 0);
                }
                case KtBinaryExpression expression -> {
                    if (isElvis(expression)) {
                        decide(expression, PartKind.ELVIS, 1);
                    } else if (withChainsAndCatches && isLogical(expression) && isChainTop(expression)) {
                        decide(expression, PartKind.OPERATORS, chainOf(expression).size());
                    }
                }
                default -> {
                }
            }
            super.visitElement(element);
        }
    }
}
