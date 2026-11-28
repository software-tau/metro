package stau.metro.core;

import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;

/// A method, class or interface metric computed one file at a time, each value reported with the key of its row.
///
/// The counterpart of [MethodMeasure] and [ClassMeasure] for a file of a [LanguageSupport]: created once per run by
/// [LanguageSupport#measure], called once per file that the support handles, on the thread of the run, inside the
/// read action of the traversal and under its progress indicator, with the same rules for cancellation and failures.
@FunctionalInterface
public interface LanguageMeasure {

    /// Measures every row of the file that has a value, reporting each to `out`.
    ///
    /// @param file    a valid file that the support handles; never `null`
    /// @param context the context of the run, for its shared inputs; never `null`
    /// @param out     where to report the values, only during this call; never `null`
    void measure(@NotNull PsiFile file, @NotNull RunContext context, @NotNull KeyedMeasurement out);
}
