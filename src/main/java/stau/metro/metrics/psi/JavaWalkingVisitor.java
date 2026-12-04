package stau.metro.metrics.psi;

import com.intellij.psi.JavaElementVisitor;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiReferenceExpression;
import org.jetbrains.annotations.NotNull;

/// A Java visitor that visits every element under the one it is accepted by, as `JavaRecursiveElementWalkingVisitor`
/// does and with its rules, but at about the cost of `JavaRecursiveElementVisitor`: the walk recurses down to a fixed
/// depth and goes on below it with a [PsiTreeWalk], so a deep tree (a chain of thousands of calls) does not overflow
/// the stack.
///
/// - An element is walked into when its `visit` method calls `super` (which ends in `visitElement`); an override
///   that does not, leaves the elements under it out.
/// - What an override runs after `super` runs before the elements under the element, except for the element the
///   visitor is accepted by, whose `super` walks the whole tree.
/// - A reference expression is visited as an expression and as a reference element, as by the recursive visitors.
/// - [#elementFinished] is called once for each element visited, after the elements under it.
///
/// While it walks, the visitor is not accepted by any other element. It checks for cancellation as it walks, runs on
/// the thread and inside the read action of the caller of `accept`, and does not catch anything.
public abstract class JavaWalkingVisitor extends JavaElementVisitor {

    private VisitorWalk walk = null;

    private VisitorWalk walk() {
        if (walk == null) {
            walk = new VisitorWalk(this, this::elementFinished);
        }
        return walk;
    }

    @Override
    public void visitElement(@NotNull PsiElement element) {
        walk().visitElement(element);
    }

    @Override
    public void visitReferenceExpression(@NotNull PsiReferenceExpression expression) {
        visitExpression(expression);
        walk().within(() -> visitReferenceElement(expression));
    }

    /// Called after the elements under a visited element; nothing by default.
    protected void elementFinished(@NotNull PsiElement element) {
    }
}
