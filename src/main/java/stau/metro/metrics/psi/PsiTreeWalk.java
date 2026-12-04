package stau.metro.metrics.psi;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;

/// Walks the PSI under an element in document order with a stack of its own instead of Java recursion, so that a tree
/// as deep as a chain of thousands of calls in generated code does not overflow the stack. For a walk that keeps state
/// between entering an element and leaving it (a nesting level, say), or that walks into only some children; a walk
/// without either is a [JavaWalkingVisitor].
///
/// The children of an element are those of `getFirstChild` and `getNextSibling`, as in `acceptChildren`. The walk
/// checks for cancellation at the start and every few dozen elements it goes into, runs on the thread and inside the
/// read action of the caller, and does not catch anything: what the [Walker] throws reaches the caller.
public final class PsiTreeWalk {

    // how many elements the walk goes into between two checks for cancellation, which cost more than a step
    private static final int CANCEL_CHECK_INTERVAL = 64;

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
        // the elements the walk went into and has not left yet, the innermost last
        PsiElement[] open = new PsiElement[64];
        int depth = 0;
        open[depth++] = root;
        int entered = 0;
        PsiElement next = root.getFirstChild();
        while (depth > 0) {
            if (next == null) {
                final PsiElement done = open[--depth];
                open[depth] = null;
                walker.leave(done);
                next = depth == 0 ? null : done.getNextSibling();
                continue;
            }
            final PsiElement element = next;
            if (walker.enter(element)) {
                if (++entered % CANCEL_CHECK_INTERVAL == 0) {
                    ProgressManager.checkCanceled();
                }
                if (depth == open.length) {
                    open = Arrays.copyOf(open, depth * 2);
                }
                open[depth++] = element;
                next = element.getFirstChild();
            } else {
                next = element.getNextSibling();
            }
        }
    }
}
