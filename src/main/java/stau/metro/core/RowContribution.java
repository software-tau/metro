package stau.metro.core;

import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;

/// What the files of a language add to the rows of a package, module or project metric.
///
/// Given by [LanguageSupport#rowContribution] and called, instead of the visitor of the accumulator of the metric,
/// once per file that the support handles, on the thread of the run and inside its read action.
@FunctionalInterface
public interface RowContribution {

    /// Adds what the file gives to the rows of `tally`, which are those of the accumulator.
    ///
    /// @param file    a valid file that the support handles; never `null`
    /// @param context the context of the run, for its shared inputs; never `null`
    /// @param tally   the rows of the accumulator, only during this call; never `null`
    void contribute(@NotNull PsiFile file, @NotNull RunContext context, @NotNull RowTally tally);
}
