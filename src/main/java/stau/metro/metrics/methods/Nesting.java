package stau.metro.metrics.methods;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.metrics.psi.PsiTreeWalk;

import java.util.Arrays;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

/// The deepest nesting of the levels that the elements of a method add, walked with [PsiTreeWalk], so that a deep
/// tree does not overflow the stack.
final class Nesting {

    private Nesting() {
    }

    /// The most levels that an element and the elements around it, up to the root, add up to; 0 if none adds any.
    ///
    /// @param levels the levels that an element adds to itself and to everything under it, asked once per element
    static int deepest(@NotNull PsiElement root, @NotNull ToIntFunction<PsiElement> levels) {
        return deepest(root, levels, null);
    }

    /// The same depth, telling the consumer, if there is one, the elements whose levels add up to it: the first of the
    /// deepest ones and those around it that add a level, the innermost first.
    static int deepest(@NotNull PsiElement root, @NotNull ToIntFunction<PsiElement> levels,
                       @Nullable Consumer<PsiElement> chain) {
        final int[] depth = {0};
        final int[] max = {0};
        final PsiElement[] innermost = {null};
        PsiTreeWalk.walk(root, new PsiTreeWalk.Walker() {
            // the levels of the elements the walk went into and has not left yet, so as not to work them out again
            private int[] openLevels = new int[64];
            private int open = 0;

            @Override
            public boolean enter(@NotNull PsiElement element) {
                final int added = levels.applyAsInt(element);
                if (depth[0] + added > max[0]) {
                    max[0] = depth[0] + added;
                    innermost[0] = element;
                }
                // nothing under a leaf: no need to go into it and leave it
                if (element.getFirstChild() == null) {
                    return false;
                }
                if (open == openLevels.length) {
                    openLevels = Arrays.copyOf(openLevels, open * 2);
                }
                openLevels[open++] = added;
                depth[0] += added;
                return true;
            }

            @Override
            public void leave(@NotNull PsiElement element) {
                depth[0] -= openLevels[--open];
            }
        });
        if (chain != null) {
            for (PsiElement element = innermost[0]; element != null; element = element == root ? null : element.getParent()) {
                if (levels.applyAsInt(element) > 0) {
                    chain.accept(element);
                }
            }
        }
        return max[0];
    }
}
