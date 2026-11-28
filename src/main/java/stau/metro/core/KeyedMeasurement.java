package stau.metro.core;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;

/// Where a [LanguageMeasure] reports its values: each under the key of its row, with the element the row navigates
/// to. Reporting the same key again replaces the earlier value. Only valid during the call to `measure` it was passed
/// to; its methods throw what [ResultSink#record(Metric, String, PsiElement, double, double)] throws.
public interface KeyedMeasurement {

    /// Reports the value of the row.
    void value(@NotNull String key, @NotNull PsiElement element, double value);

    /// Reports the value of a ratio metric for the row as a numerator and a denominator, which are kept apart.
    void ratio(@NotNull String key, @NotNull PsiElement element, double numerator, double denominator);
}
