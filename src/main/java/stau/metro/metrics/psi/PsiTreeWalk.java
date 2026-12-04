package stau.metro.metrics.psi;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.Deque;

/// Walks the PSI under an element in document order with a stack of its own instead of Java recursion, so that a tree
/// as deep as a chain of thousands of calls in generated code does not overflow the stack. For a walk that keeps state
/// between entering an element and leaving it (a nesting level, say), or that walks into only some children; a walk
/// without either is a `JavaRecursiveElementWalkingVisitor`.
///
/// The children of an element are those of `getFirstChild` and `getNextSibling`, as in `acceptChildren`. The walk
/// checks for cancellation at each element it goes into, runs on the thread and inside the read action of the caller,
/// and does not catch anything: what the [Walker] throws reaches the caller.
public final class PsiTreeWalk {

    private PsiTreeWalk() {
    }

    /// What a walk does at each element.
    public interface Walker {

        /// Called on reaching each element, the root first, before its children.
        ///
        /// @return whether the walk goes into the children of the element
        boolean enter(@NotNull PsiElement element);

        /// Called after the children of each element that [#enter] went into (the root included), never for any
        /// other; nothing by default.
        default void leave(@NotNull PsiElement element) {
        }
    }

    /// Walks the root and the elements under it.
    public static void walk(@NotNull PsiElement root, @NotNull Walker walker) {
        ProgressManager.checkCanceled();
        if (!walker.enter(root)) {
            return;
        }
        // the elements the walk went into and has not left yet, innermost first
        final Deque<PsiElement> open = new ArrayDeque<>();
        open.push(root);
        PsiElement next = root.getFirstChild();
        while (!open.isEmpty()) {
            if (next == null) {
                final PsiElement done = open.pop();
                walker.leave(done);
                next = done == root ? null : done.getNextSibling();
                continue;
            }
            final PsiElement element = next;
            if (walker.enter(element)) {
                ProgressManager.checkCanceled();
                open.push(element);
                next = element.getFirstChild();
            } else {
                next = element.getNextSibling();
            }
        }
    }
}
