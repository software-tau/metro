package stau.metro.metrics.methods;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import stau.metro.metrics.psi.PsiTreeWalk;

import java.util.function.ToIntFunction;

/// The deepest nesting of the levels that the elements of a method add, walked with [PsiTreeWalk], so that a deep
/// tree does not overflow the stack.
final class Nesting {

    private Nesting() {
    }

    /// The most levels that an element and the elements around it, up to the root, add up to; 0 if none adds any.
    ///
    /// @param levels the levels that an element adds to itself and to everything under it, always the same for one
    ///               element
    static int deepest(@NotNull PsiElement root, @NotNull ToIntFunction<PsiElement> levels) {
        final int[] depth = {0};
        final int[] max = {0};
        PsiTreeWalk.walk(root, new PsiTreeWalk.Walker() {
            @Override
            public boolean enter(@NotNull PsiElement element) {
                depth[0] += levels.applyAsInt(element);
                max[0] = Math.max(max[0], depth[0]);
                return true;
            }

            @Override
            public void leave(@NotNull PsiElement element) {
                depth[0] -= levels.applyAsInt(element);
            }
        });
        return max[0];
    }
}
