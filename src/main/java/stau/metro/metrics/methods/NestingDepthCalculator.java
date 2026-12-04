package stau.metro.metrics.methods;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.MethodTraits;

/// The deepest nesting of bodies in the method: the branches of an `if`, the loops, `switch`, `try`, `catch`,
/// `finally` and `synchronized` bodies, initializer blocks, lambdas, local and anonymous classes and bare blocks each add a level, with
/// or without braces. An `else if` and the block of a `case` group or rule add none.
class NestingDepthCalculator implements MethodMeasure {

    @Override
    public void measure(final @NotNull PsiMethod method, final @NotNull RunContext context, final @NotNull Measurement out) {
        if (!MethodTraits.isAbstract(method)) {
            out.value(depthOf(method, true));
        }
    }

    /// The depth of the method; the quality criteria profiles leave out the levels of lambdas and local and anonymous classes (`withNestedCode` false).
    static int depthOf(final @NotNull PsiMethod method, final boolean withNestedCode) {
        return Nesting.deepest(method, element -> levels(element, withNestedCode));
    }

    // The levels the element adds: one as a body of an if or a loop without braces (a block adds its own instead), and
    // one if it has a level of its own, so that a switch as the body of a loop without braces adds two
    private static int levels(final PsiElement element, final boolean withNestedCode) {
        return (isBodyWithoutBlock(element) ? 1 : 0) + (hasOwnLevel(element, withNestedCode) ? 1 : 0);
    }

    // A branch of an if (not an else if) or the body of a loop, that is not a block
    private static boolean isBodyWithoutBlock(final PsiElement element) {
        if (!(element instanceof PsiStatement) || element instanceof PsiBlockStatement) {
            return false;
        }
        return switch (element.getParent()) {
            case PsiIfStatement statement -> element == statement.getThenBranch()
                    || element == statement.getElseBranch() && !(element instanceof PsiIfStatement);
            case PsiForStatement statement -> element == statement.getBody();
            case PsiForeachStatement statement -> element == statement.getBody();
            case PsiWhileStatement statement -> element == statement.getBody();
            case PsiDoWhileStatement statement -> element == statement.getBody();
            case null, default -> false;
        };
    }

    private static boolean hasOwnLevel(final PsiElement element, final boolean withNestedCode) {
        return switch (element) {
            // a block, except that of a case rule or a case group
            case PsiBlockStatement statement -> {
                final PsiElement parent = statement.getParent();
                yield !(parent instanceof PsiSwitchLabeledRuleStatement
                        || parent instanceof PsiCodeBlock && parent.getParent() instanceof PsiSwitchBlock);
            }
            case PsiCodeBlock block -> {
                final PsiElement parent = block.getParent();
                yield parent instanceof PsiTryStatement || parent instanceof PsiCatchSection
                        || parent instanceof PsiSynchronizedStatement
                        || parent instanceof PsiClassInitializer && withNestedCode;
            }
            case PsiSwitchStatement ignored -> true;
            case PsiSwitchExpression ignored -> true;
            case PsiLambdaExpression ignored -> withNestedCode;
            case PsiTypeParameter ignored -> false;
            case PsiClass ignored -> withNestedCode;
            default -> false;
        };
    }
}
