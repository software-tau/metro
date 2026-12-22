package stau.metro.metrics.methods;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.metrics.complexity.CyclomaticComplexity;
import stau.metro.metrics.complexity.FileHalstead;
import stau.metro.metrics.complexity.HalsteadVisitor;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ControlFlow;
import stau.metro.metrics.psi.CurrentFileCache;

/// The counts that the three quality criteria profiles of a method add up. The cyclomatic complexity leaves out
/// `&&`, `||` and `catch`.
record QCPCounts(int halsteadLength, double halsteadDifficulty, int cyclomaticComplexity, int controlStatements, int executableStatements, int branchStatements, int maxNestingDepth) {

    /// The counts of the method, worked out once per method for the three profiles.
    static QCPCounts of(final @NotNull PsiMethod method, final @NotNull RunContext context) {
        return context.get(CurrentFileCache.INPUT).methodValue(method, QCPCounts.class,
                m -> countsOf(m, FileHalstead.ofMethod(m, context),
                        CyclomaticComplexity.branchesOfMethod(m, context)));
    }

    // the Halstead counts and the cyclomatic complexity of the method come from the traversals that other metrics share
    private static QCPCounts countsOf(final @NotNull PsiMethod method, final @NotNull HalsteadVisitor halstead,
                                      final int cyclomaticComplexity) {
        final ControlStatementCounter control = new ControlStatementCounter();
        method.accept(control);
        final BranchCounter branches = new BranchCounter();
        method.accept(branches);
        return new QCPCounts(halstead.getLength(), halstead.getDifficulty(),
                cyclomaticComplexity, control.controlStatements,
                NumExecutableStatementsCalculator.count(method), branches.branches,
                NestingDepthCalculator.depthOf(method, false));
    }

    // continue and break, as Number of branch statements counts them
    private static final class BranchCounter extends JavaRecursiveElementWalkingVisitor {

        private int branches = 0;

        @Override
        public void visitContinueStatement(final @NotNull PsiContinueStatement statement) {
            branches++;
            super.visitContinueStatement(statement);
        }

        @Override
        public void visitBreakStatement(final @NotNull PsiBreakStatement statement) {
            if (ControlFlow.isBranch(statement)) {
                branches++;
            }
            super.visitBreakStatement(statement);
        }
    }
}
