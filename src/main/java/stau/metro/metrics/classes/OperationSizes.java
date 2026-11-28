package stau.metro.metrics.classes;

import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiBlockStatement;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiEmptyStatement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiStatement;
import org.jetbrains.annotations.NotNull;
import stau.metro.metrics.psi.ClassMembers;

import java.util.ArrayList;
import java.util.List;

/// The number of statements of each operation (method with a body) of a class, shared by the operation size measures.
final class OperationSizes {

    private OperationSizes() {
    }

    /// The number of statements of each method with a body of the class, in source order. Empty when the class has
    /// no method with a body.
    ///
    /// The statements of an operation are all those inside its body, those of its lambdas and of its local and
    /// anonymous classes included; empty statements and blocks do not count. Constructors are operations; nested
    /// classes are not part of the operations of their outer class.
    ///
    /// Runs in the caller's read action.
    static @NotNull List<Integer> of(@NotNull PsiClass aClass) {
        final List<Integer> sizes = new ArrayList<>();
        for (final PsiMethod method : ClassMembers.declaredMethods(aClass)) {
            if (method.getBody() != null) {
                final Counter counter = new Counter();
                method.getBody().accept(counter);
                sizes.add(counter.statements);
            }
        }
        return sizes;
    }

    private static final class Counter extends JavaRecursiveElementWalkingVisitor {

        private int statements = 0;

        @Override
        public void visitStatement(@NotNull PsiStatement statement) {
            if (!(statement instanceof PsiEmptyStatement) && !(statement instanceof PsiBlockStatement)) {
                statements++;
            }
            super.visitStatement(statement);
        }
    }
}
