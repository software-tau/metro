package stau.metro.metrics.psi;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Whether an expression is a compile-time constant (JLS 15.29).
///
/// An instance remembers its answers, so that constants defined from other constants are followed once however many
/// expressions use them. It keeps PSI and does not see it change: a run takes the one of the file in progress
/// ([CurrentFileCache#constantExpressions]). It reads PSI, so it runs inside a read action, and checks for cancellation
/// at each expression. Not thread-safe.
public final class ConstantExpressions {

    private final Map<PsiExpression, Boolean> answers = new HashMap<>();

    /// The answer for a single expression, remembering nothing; a caller with more to ask keeps an instance.
    public static boolean isEvaluatedAtCompileTime(@Nullable PsiExpression expression) {
        return new ConstantExpressions().isConstant(expression);
    }

    // An expression being followed, with the parts of it that have not been looked at yet
    private record Step(PsiExpression expression, Iterator<PsiExpression> parts) {
    }

    /// Whether the expression is a compile-time constant; `false` for `null`, a missing part of incomplete code. An
    /// expression is a constant when all its parts are, so the first that is not ends the search. The search keeps a
    /// stack of its own, so a chain of thousands of constants does not overflow that of the thread.
    public boolean isConstant(@Nullable PsiExpression expression) {
        final Boolean answer = answers.get(expression);
        if (answer != null) {
            return answer;
        }
        // each expression in the path is a part of the one before
        final Deque<Step> path = new ArrayDeque<>();
        final Set<PsiExpression> inPath = new HashSet<>();
        PsiExpression next = expression;
        do {
            ProgressManager.checkCanceled();
            if (inPath.contains(next)) {
                // constants defined in a cycle are not constants; the search was cut short, so nothing is remembered
                return false;
            }
            final List<PsiExpression> parts = next == null ? null : remainingParts(next);
            if (parts == null) {
                if (next != null) {
                    answers.put(next, false);
                }
                path.forEach(step -> answers.put(step.expression(), false));
                return false;
            }
            path.push(new Step(next, parts.iterator()));
            inPath.add(next);
            while (!path.isEmpty() && !path.peek().parts().hasNext()) {
                final PsiExpression done = path.pop().expression();
                inPath.remove(done);
                answers.put(done, true);
            }
            next = path.isEmpty() ? null : path.peek().parts().next();
        } while (!path.isEmpty());
        return true;
    }

    /// The constant at the start of `a + b + c`: its first operands, two or more, when they are constants and the one
    /// after them is not. Operators of the same precedence group from the left, so `"a" + "b" + name` is
    /// `("a" + "b") + name`: the compiler evaluates its start, which the PSI does not give as an expression. Empty if
    /// there is none, or if the whole expression is a constant.
    public @NotNull List<PsiExpression> constantStart(@NotNull PsiPolyadicExpression expression) {
        final PsiExpression[] operands = expression.getOperands();
        int constants = 0;
        while (constants < operands.length && isConstant(operands[constants])) {
            constants++;
        }
        return constants < 2 || constants == operands.length ? List.of()
                : Arrays.asList(operands).subList(0, constants);
    }

    // As partsOf, but with no parts left to look at in an expression whose answer is known
    private @Nullable List<PsiExpression> remainingParts(PsiExpression expression) {
        final Boolean answer = answers.get(expression);
        if (answer != null) {
            return answer ? List.of() : null;
        }
        return partsOf(expression);
    }

    // The expressions that must be constants for the expression to be one (null for one that is missing); null if it
    // is not a constant whatever its parts are
    private static @Nullable List<PsiExpression> partsOf(PsiExpression expression) {
        return switch (expression) {
            // JLS 15.29: the literals of a primitive type and the strings, not `null`
            case PsiLiteralExpression literal -> PsiTypes.nullType().equals(literal.getType()) ? null : List.of();
            case PsiPolyadicExpression polyadicExpression -> Arrays.asList(polyadicExpression.getOperands());
            case PsiPrefixExpression prefixExpression -> Collections.singletonList(prefixExpression.getOperand());
            case PsiReferenceExpression referenceExpression ->
                    !(referenceExpression.getQualifier() instanceof PsiThisExpression)
                            && referenceExpression.resolve() instanceof PsiVariable variable
                            && variable.hasModifierProperty(PsiModifier.FINAL)
                            // JLS 4.12.4 (constant variable) and 15.29 (constant expression):
                            // only a variable of primitive type or String is a constant variable
                            && isTypeOfConstants(variable.getType())
                            ? Collections.singletonList(variable.getInitializer()) : null;
            case PsiParenthesizedExpression parenthesizedExpression ->
                    Collections.singletonList(parenthesizedExpression.getExpression());
            case PsiConditionalExpression conditionalExpression ->
                    Arrays.asList(conditionalExpression.getCondition(), conditionalExpression.getThenExpression(),
                            conditionalExpression.getElseExpression());
            // JLS 15.29: only a cast to a primitive type or String
            case PsiTypeCastExpression typeCastExpression ->
                    typeCastExpression.getCastType() != null
                            && isTypeOfConstants(typeCastExpression.getCastType().getType())
                            ? Collections.singletonList(typeCastExpression.getOperand()) : null;
            default -> null;
        };
    }

    private static boolean isTypeOfConstants(PsiType type) {
        return type instanceof PsiPrimitiveType || type.equalsToText(CommonClassNames.JAVA_LANG_STRING);
    }
}
