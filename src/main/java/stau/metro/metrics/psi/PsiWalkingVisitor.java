package stau.metro.metrics.psi;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import org.jetbrains.annotations.NotNull;

/// A visitor of any language that visits every element under the one it is accepted by, as
/// `PsiRecursiveElementWalkingVisitor` does and with its rules, with the cheaper walk of [JavaWalkingVisitor], so a
/// deep tree does not overflow the stack. An element is walked into when its `visit` method calls `super` (which ends
/// in `visitElement`); what an override runs after `super` runs before the elements under the element, except for the
/// element the visitor is accepted by. Only the file it is accepted by is walked, not the other roots of a file of
/// several languages.
///
/// While it walks, the visitor is not accepted by any other element. It checks for cancellation as it walks, runs on
/// the thread and inside the read action of the caller of `accept`, and does not catch anything.
public abstract class PsiWalkingVisitor extends PsiElementVisitor {

    private VisitorWalk walk = null;

    @Override
    public void visitElement(@NotNull PsiElement element) {
        if (walk == null) {
            walk = new VisitorWalk(this, finished -> {
            });
        }
        walk.visitElement(element);
    }
}
