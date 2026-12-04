package stau.metro.core;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;

/// Where a computation reports the values it computes, one per element of the level of its metric.
///
/// The level a value is filed under comes from [Metric#getLevel()], not from the caller. The `element` is an
/// instance of [MetricLevel#elementType()] of that level:
///
/// | Level                       | Element                                  |
/// |-----------------------------|------------------------------------------|
/// | `METHOD`                    | `PsiMethod`                              |
/// | `CLASS`, `INTERFACE`        | `PsiClass`                               |
/// | `PACKAGE`                   | `PsiPackage`                             |
/// | `MODULE`                    | `Module`                                 |
/// | `FILE_TYPE`                 | `FileType`                               |
/// | `PROJECT`                   | the `Project` of the run                 |
///
/// The methods are called from a computation, on the thread of the run and inside the read action of the
/// traversal or of [RunAccumulator#finish], so an implementation may read
/// PSI of the element. They are not safe to call from several threads at once. No argument is ever null.
///
/// An element that is not of the type of the level of the metric is a programming error: the implementation
/// throws an [IllegalArgumentException] and records nothing. An element that is no longer valid is the caller's
/// responsibility; the sink does not check for it. A class or interface without a qualified name (an anonymous
/// one) has no key to file the value under, so the sink records neither a value nor an element for it. Two classes,
/// interfaces or methods of different files with the same key (the same class in two modules) are two rows: the
/// sink tells them apart by their file.
public interface ResultSink {

    /// Records the value of the metric for the element, replacing any value recorded before for that element.
    ///
    /// @param element an instance of `metric.getLevel().elementType()`; for `PROJECT`, the `Project`
    /// @throws IllegalArgumentException if the element is not of the type of the level of the metric
    void record(@NotNull Metric metric, @NotNull Object element, double value);

    /// Records the value of a ratio metric for the element as a numerator and a denominator, which are kept
    /// apart so that a view can show both.
    ///
    /// @param element     an instance of `metric.getLevel().elementType()`; for `PROJECT`, the `Project`
    /// @param numerator   normally an integer
    /// @param denominator normally a positive integer
    /// @throws IllegalArgumentException if the element is not of the type of the level of the metric
    void record(@NotNull Metric metric, @NotNull Object element, double numerator, double denominator);

    /// Records a value under a key the caller gives, for a row whose element is not a `PsiMethod` or a `PsiClass`.
    ///
    /// Used by a [LanguageMeasure], whose rows are declarations of another language. The value replaces any value
    /// recorded before under that key for the metric by an element of the same file, and the element is kept so that
    /// the view can navigate to it.
    /// A plain value is recorded as `value / 1`.
    ///
    /// @throws IllegalArgumentException if the metric is not a method, class or interface metric
    void record(@NotNull Metric metric, @NotNull String key, @NotNull PsiElement element,
                double numerator, double denominator);
}
