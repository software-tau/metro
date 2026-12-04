package stau.metro.core;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;

/// The rows of an accumulator, as a [RowContribution] sees them: the rows of an element are those of the metric
/// for it (its package, its module, the project), whatever its language. `addDenominator` is for ratio metrics only.
public interface RowTally {

    /// Creates the rows of the element that do not exist yet.
    void addRows(@NotNull PsiElement element);

    /// Adds to the rows of the element, created with [#addRows]; for a ratio metric, to their numerators; for a
    /// metric of the highest value, offers the amount, which a row keeps if it is higher than the one it has.
    void add(@NotNull PsiElement element, int amount);

    /// Adds to the denominators of the rows of the element, created with [#addRows]; only for a ratio metric, and
    /// [UnsupportedOperationException] for any other.
    void addDenominator(@NotNull PsiElement element, int amount);
}
