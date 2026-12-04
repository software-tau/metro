package stau.metro.metrics.psi;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import org.jetbrains.annotations.NotNull;

import java.util.function.Consumer;

/// The walk behind [JavaWalkingVisitor] and [PsiWalkingVisitor]: the first `visitElement` of the visitor starts a walk
/// from that element, which hands every element under it to the visitor in document order; a later `visitElement`,
/// while the walk is on, means the element being visited is walked into. Each element visited, the root included, is
/// finished once, after the elements under it.
///
/// The walk recurses as plain Java down to a fixed depth, which is as fast as the recursive visitors and deep enough
/// for any code written by hand, and goes on below that depth with the stack of a [PsiTreeWalk], so that a deeper tree
/// (a chain of thousands of calls in generated code) does not overflow the stack of the thread.
final class VisitorWalk implements PsiTreeWalk.Walker {

    // how deep the walk recurses before it goes on with a stack of its own
    private static final int RECURSION_LIMIT = 100;
    // how many elements the walk visits between two checks for cancellation, which cost more than a visit
    private static final int CANCEL_CHECK_INTERVAL = 64;

    private final PsiElementVisitor visitor;
    private final Consumer<PsiElement> finished;
    private boolean walking = false;
    private boolean goesIn = false;
    private int visited = 0;
    // the element a walk with a stack of its own started from, visited already
    private PsiElement stackRoot = null;

    VisitorWalk(@NotNull PsiElementVisitor visitor, @NotNull Consumer<PsiElement> finished) {
        this.visitor = visitor;
        this.finished = finished;
    }

    /// What `visitElement` of the visitor does: walks from the element, or, during a walk, goes into it.
    void visitElement(@NotNull PsiElement element) {
        if (walking) {
            goesIn = true;
            return;
        }
        walking = true;
        try {
            ProgressManager.checkCanceled();
            walkUnder(element, 0);
            finished.accept(element);
        } finally {
            walking = false;
            stackRoot = null;
        }
    }

    /// Runs the visit as part of the walk of the element just walked from, or of the one being walked, so that it
    /// starts no walk of its own.
    void within(@NotNull Runnable visit) {
        if (walking) {
            visit.run();
            return;
        }
        walking = true;
        try {
            visit.run();
        } finally {
            walking = false;
        }
    }

    private void walkUnder(PsiElement parent, int depth) {
        for (PsiElement child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (visit(child)) {
                if (depth < RECURSION_LIMIT) {
                    walkUnder(child, depth + 1);
                } else {
                    stackRoot = child;
                    PsiTreeWalk.walk(child, this);
                    stackRoot = null;
                }
            }
            finished.accept(child);
        }
    }

    // whether the visit of the element walks into it
    private boolean visit(PsiElement element) {
        if (++visited % CANCEL_CHECK_INTERVAL == 0) {
            ProgressManager.checkCanceled();
        }
        goesIn = false;
        element.accept(visitor);
        return goesIn;
    }

    @Override
    public boolean enter(@NotNull PsiElement element) {
        if (element == stackRoot) {
            return true;
        }
        final boolean in = visit(element);
        if (!in) {
            finished.accept(element);
        }
        return in;
    }

    @Override
    public void leave(@NotNull PsiElement element) {
        // the element the walk with a stack started from is finished as part of the recursion above it
        if (element != stackRoot) {
            finished.accept(element);
        }
    }
}
