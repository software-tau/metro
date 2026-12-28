package stau.metro.metrics.complexity;

import com.intellij.psi.*;
import com.intellij.psi.javadoc.PsiDocComment;
import org.jetbrains.annotations.NotNull;
import stau.metro.metrics.psi.CodeText;
import stau.metro.metrics.psi.ConstantExpressions;
import stau.metro.metrics.psi.JavaWalkingVisitor;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// Collects Halstead's operators and operands of the code it visits (a method or a class, with `accept`) and gives the
/// Halstead measures computed from them.
///
/// Operators: every keyword (`if`, `return`, `new`, modifiers, primitive types, `void`...), the symbol of each
/// arithmetic, relational, logical, assignment and unary operation, `?:`, and each call of a method that resolves,
/// told apart by the method it calls. Operands: each reference that resolves to a
/// variable or field, by its text (so `this.item` and `item` are two operands), and each literal, `true`, `false`
/// and `null` included, by its text. A qualified name that goes through variables, `a.b.c`, is one operand, the
/// whole name: `a.b` and `a` are part of it and count for nothing. An expression the compiler evaluates as a
/// constant is a single operand, by its text, and so is `"a" + "b"` in `"a" + "b" + name`; a variable declared with an
/// initializer adds the operator `=` and its name as an operand. The annotations, with their arguments, and the
/// comments, those of the documentation with their references included, count for nothing.
///
/// The text of an operand leaves out the layout of the code, its spaces, line breaks and comments
/// ([CodeText#withoutLayout]), so that `MAX + 1` and `MAX+1` are the same operand and reformatting the code does not
/// change the measures.
///
/// The walk is a [JavaWalkingVisitor], so a deep tree (a chain of thousands of calls) does not overflow the stack. An
/// instance is for one traversal.
public class HalsteadVisitor extends JavaWalkingVisitor {

    private final ConstantExpressions constants;
    // the text of each operator, and the method of each call
    private final Set<Object> operators = new HashSet<>();
    private final Set<String> operands = new HashSet<>();
    // the parts of the constants that a longer expression starts with, which count as one operand
    private final Set<PsiExpression> partsOfConstants = new HashSet<>();
    private int operatorCount = 0;
    private int operandCount = 0;

    /// A visitor that works out the constants of the code on its own.
    public HalsteadVisitor() {
        this(new ConstantExpressions());
    }

    /// A visitor that shares the answers about constants with others of the same file.
    public HalsteadVisitor(@NotNull ConstantExpressions constants) {
        this.constants = constants;
    }

    private void addOperator(final Object operator) {
        operatorCount++;
        operators.add(operator);
    }

    private void addOperand(final String operand) {
        operandCount++;
        operands.add(operand);
    }

    // A constant expression counts as one operand and its parts count for nothing
    private boolean addIfConstant(final PsiExpression expression) {
        if (partsOfConstants.contains(expression)) {
            return true;
        }
        if (!constants.isConstant(expression)) {
            return false;
        }
        addOperand(CodeText.withoutLayout(expression));
        return true;
    }

    @Override
    public void visitReferenceExpression(@NotNull PsiReferenceExpression expression) {
        if (partsOfConstants.contains(expression)) {
            return;
        }
        if (expression.resolve() instanceof PsiVariable && !isQualifierOfVariable(expression)) {
            addOperand(CodeText.withoutLayout(expression));
        }
        super.visitReferenceExpression(expression);
    }

    // `a.b` in `a.b.c` when c is a variable or field: part of the operand `a.b.c`
    private static boolean isQualifierOfVariable(PsiReferenceExpression expression) {
        return expression.getParent() instanceof PsiReferenceExpression parent
                && parent.getQualifierExpression() == expression
                && parent.resolve() instanceof PsiVariable;
    }

    @Override
    public void visitVariable(@NotNull PsiVariable variable) {
        if (variable.getInitializer() != null) {
            addOperator("=");
            addOperand(variable.getName());
        }
        super.visitVariable(variable);
    }

    @Override
    public void visitLiteralExpression(@NotNull PsiLiteralExpression expression) {
        // not visited further: the keywords true, false and null are operands, not operators
        if (!partsOfConstants.contains(expression)) {
            addOperand(expression.getText());
        }
    }

    @Override
    public void visitParenthesizedExpression(@NotNull PsiParenthesizedExpression expression) {
        if (!partsOfConstants.contains(expression)) {
            super.visitParenthesizedExpression(expression);
        }
    }

    @Override
    public void visitAnnotation(@NotNull PsiAnnotation annotation) {
    }

    @Override
    public void visitDocComment(@NotNull PsiDocComment comment) {
        // the parameter types of a reference such as {@link #get(int)} are keywords, but not of the code
    }

    @Override
    public void visitPolyadicExpression(@NotNull PsiPolyadicExpression expression) {
        if (addIfConstant(expression)) {
            return;
        }
        final List<PsiExpression> constantStart = constants.constantStart(expression);
        if (!constantStart.isEmpty()) {
            addOperand(CodeText.withoutLayout(constantStart.getFirst(), constantStart.getLast()));
            partsOfConstants.addAll(constantStart);
        }
        final PsiExpression[] operands = expression.getOperands();
        for (int i = Math.max(1, constantStart.size()); i < operands.length; i++) {
            final PsiJavaToken token = expression.getTokenBeforeOperand(operands[i]);
            if (token != null) {
                addOperator(token.getText());
            }
        }
        super.visitPolyadicExpression(expression);
    }

    @Override
    public void visitAssignmentExpression(@NotNull PsiAssignmentExpression expression) {
        addOperator(expression.getOperationSign().getText());
        super.visitAssignmentExpression(expression);
    }

    @Override
    public void visitConditionalExpression(@NotNull PsiConditionalExpression expression) {
        if (addIfConstant(expression)) {
            return;
        }
        addOperator("?:");
        super.visitConditionalExpression(expression);
    }

    @Override
    public void visitUnaryExpression(@NotNull PsiUnaryExpression expression) {
        if (addIfConstant(expression)) {
            return;
        }
        addOperator(expression.getOperationSign().getText());
        super.visitUnaryExpression(expression);
    }

    @Override
    public void visitTypeCastExpression(@NotNull PsiTypeCastExpression expression) {
        if (addIfConstant(expression)) {
            return;
        }
        super.visitTypeCastExpression(expression);
    }

    @Override
    public void visitKeyword(@NotNull PsiKeyword psiKeyword) {
        addOperator(psiKeyword.getText());
        super.visitKeyword(psiKeyword);
    }

    @Override
    public void visitMethodCallExpression(@NotNull PsiMethodCallExpression callExpression) {
        final PsiMethod method = callExpression.resolveMethod();
        if (method != null) {
            addOperator(method);
        }
        super.visitMethodCallExpression(callExpression);
    }

    /// Halstead length: the number of operators plus the number of operands, repeats included.
    public int getLength() {
        return operatorCount + operandCount;
    }

    /// Halstead vocabulary: the number of distinct operators plus the number of distinct operands.
    public int getVocabulary() {
        return operators.size() + operands.size();
    }

    /// Halstead difficulty: half the distinct operators times the operands per distinct operand; 0 without operands.
    public double getDifficulty() {
        if (operands.isEmpty()) {
            return 0.0;
        }
        // (n1 / 2) * (N2 / n2), grouped as the formula reads
        return (operators.size() / 2.0) * ((double) operandCount / operands.size());
    }

    /// Halstead volume: the length times the base-2 logarithm of the vocabulary; 0 for an empty vocabulary.
    /// [StrictMath] keeps the last digit the same on every processor, as the golden files and the baselines need.
    public double getVolume() {
        final int vocabulary = getVocabulary();
        if (vocabulary == 0) {
            return 0.0;
        }
        return getLength() * StrictMath.log(vocabulary) / StrictMath.log(2.0);
    }

    /// Halstead effort: the difficulty times the volume.
    public double getEffort() {
        return getDifficulty() * getVolume();
    }

    /// Halstead's estimate of the bugs: the effort to the power of two thirds, divided by 3000.
    public double getBugs() {
        return StrictMath.pow(getEffort(), 2.0 / 3.0) / 3000.0;
    }
}
