package stau.metro.metrics.psi;

import com.intellij.psi.*;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/// Whether an expression is a compile-time constant.
public final class ConstantExpressions {
    private ConstantExpressions() {
    }

    public static boolean isEvaluatedAtCompileTime(PsiExpression expression) {
        return isEvaluatedAtCompileTime(expression, new HashSet<>());
    }

    // visited: the variables whose initializer is being followed, so that constants defined in a cycle end (and are
    // not constants)
    private static boolean isEvaluatedAtCompileTime(PsiExpression expression, Set<PsiVariable> visited) {
        return switch (expression) {
            case PsiLiteralExpression _ -> true;
            case PsiPolyadicExpression polyadicExpression ->
                    Arrays.stream(polyadicExpression.getOperands()).allMatch(o -> isEvaluatedAtCompileTime(o, visited));
            case PsiPrefixExpression prefixExpression ->
                    isEvaluatedAtCompileTime(prefixExpression.getOperand(), visited);
            case PsiReferenceExpression referenceExpression ->
                    !(referenceExpression.getQualifier() instanceof PsiThisExpression)
                            && referenceExpression.resolve() instanceof PsiVariable variable
                            && variable.hasModifierProperty(PsiModifier.FINAL)
                            // JLS 4.12.4 (constant variable) and 15.29 (constant expression):
                            // only a variable of primitive type or String is a constant variable
                            && (variable.getType() instanceof PsiPrimitiveType
                                    || variable.getType().equalsToText(CommonClassNames.JAVA_LANG_STRING))
                            && initializerIsEvaluatedAtCompileTime(variable, visited);
            case PsiParenthesizedExpression parenthesizedExpression ->
                    isEvaluatedAtCompileTime(parenthesizedExpression.getExpression(), visited);
            case PsiConditionalExpression conditionalExpression ->
                    isEvaluatedAtCompileTime(conditionalExpression.getCondition(), visited)
                            && isEvaluatedAtCompileTime(conditionalExpression.getThenExpression(), visited)
                            && isEvaluatedAtCompileTime(conditionalExpression.getElseExpression(), visited);
            case PsiTypeCastExpression typeCastExpression ->
                    isEvaluatedAtCompileTime(typeCastExpression.getOperand(), visited);
            case null, default -> false;
        };
    }

    private static boolean initializerIsEvaluatedAtCompileTime(PsiVariable variable, Set<PsiVariable> visited) {
        if (!visited.add(variable)) {
            return false;
        }
        final boolean evaluated = isEvaluatedAtCompileTime(variable.getInitializer(), visited);
        visited.remove(variable);
        return evaluated;
    }
}
