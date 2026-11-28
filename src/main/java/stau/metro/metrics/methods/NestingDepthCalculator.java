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
        final Visitor visitor = new Visitor(withNestedCode);
        method.accept(visitor);
        return visitor.max;
    }

    private static final class Visitor extends JavaRecursiveElementVisitor {

        private final boolean withNestedCode;
        private int depth = 0;
        private int max = 0;

        Visitor(final boolean withNestedCode) {
            this.withNestedCode = withNestedCode;
        }

        private void enter() {
            depth++;
            max = Math.max(max, depth);
        }

        // The body of an if or a loop: a block adds its own level when visited, any other statement adds it here
        private void visitBody(final PsiStatement body) {
            if (body == null) {
                return;
            }
            if (body instanceof PsiBlockStatement) {
                body.accept(this);
            } else {
                enter();
                body.accept(this);
                depth--;
            }
        }

        private void visitChildrenWithBody(final PsiElement statement, final PsiStatement body) {
            for (PsiElement child = statement.getFirstChild(); child != null; child = child.getNextSibling()) {
                if (child == body) {
                    visitBody(body);
                } else {
                    child.accept(this);
                }
            }
        }

        @Override
        public void visitIfStatement(final @NotNull PsiIfStatement statement) {
            final PsiStatement elseBranch = statement.getElseBranch();
            for (PsiElement child = statement.getFirstChild(); child != null; child = child.getNextSibling()) {
                if (child == statement.getThenBranch() || child == elseBranch && !(elseBranch instanceof PsiIfStatement)) {
                    visitBody((PsiStatement) child);
                } else {
                    child.accept(this);
                }
            }
        }

        @Override
        public void visitForStatement(final @NotNull PsiForStatement statement) {
            visitChildrenWithBody(statement, statement.getBody());
        }

        @Override
        public void visitForeachStatement(final @NotNull PsiForeachStatement statement) {
            visitChildrenWithBody(statement, statement.getBody());
        }

        @Override
        public void visitWhileStatement(final @NotNull PsiWhileStatement statement) {
            visitChildrenWithBody(statement, statement.getBody());
        }

        @Override
        public void visitDoWhileStatement(final @NotNull PsiDoWhileStatement statement) {
            visitChildrenWithBody(statement, statement.getBody());
        }

        @Override
        public void visitBlockStatement(final @NotNull PsiBlockStatement statement) {
            final PsiElement parent = statement.getParent();
            if (parent instanceof PsiSwitchLabeledRuleStatement
                    || parent instanceof PsiCodeBlock && parent.getParent() instanceof PsiSwitchBlock) {
                super.visitBlockStatement(statement);
                return;
            }
            enter();
            super.visitBlockStatement(statement);
            depth--;
        }

        @Override
        public void visitCodeBlock(final @NotNull PsiCodeBlock block) {
            final PsiElement parent = block.getParent();
            if (parent instanceof PsiTryStatement || parent instanceof PsiCatchSection
                    || parent instanceof PsiSynchronizedStatement
                    || parent instanceof PsiClassInitializer && withNestedCode) {
                enter();
                super.visitCodeBlock(block);
                depth--;
            } else {
                super.visitCodeBlock(block);
            }
        }

        @Override
        public void visitSwitchStatement(final @NotNull PsiSwitchStatement statement) {
            enter();
            super.visitSwitchStatement(statement);
            depth--;
        }

        @Override
        public void visitSwitchExpression(final @NotNull PsiSwitchExpression expression) {
            enter();
            super.visitSwitchExpression(expression);
            depth--;
        }

        @Override
        public void visitLambdaExpression(final @NotNull PsiLambdaExpression expression) {
            if (!withNestedCode) {
                super.visitLambdaExpression(expression);
                return;
            }
            enter();
            super.visitLambdaExpression(expression);
            depth--;
        }

        @Override
        public void visitClass(final @NotNull PsiClass aClass) {
            if (aClass instanceof PsiTypeParameter) {
                super.visitClass(aClass);
                return;
            }
            if (!withNestedCode) {
                super.visitClass(aClass);
                return;
            }
            enter();
            super.visitClass(aClass);
            depth--;
        }
    }
}
