package stau.metro.core;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;

/// Who is told what adds up to the value of a metric, by the same walk that counts it: the amounts of the parts of a
/// value are the value. A run has none, and then a walk does nothing for the parts.
@FunctionalInterface
public interface PartCollector {

    /// Called where the walk counts, in the order of the walk, which may not be that of the code.
    ///
    /// @param element what counts, or what stands for it in the code (the `else` keyword, a logical operator)
    /// @param amount  how much of the value it is, 1 or more; 0 or more for a [PartKind#METHOD]
    /// @param nesting how much of the amount comes from the code around the element, for a metric that counts it
    void add(@NotNull PsiElement element, @NotNull PartKind kind, int amount, int nesting);
}
