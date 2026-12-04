package stau.metro.core;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;

/// A metric of classes or of interfaces computed one class at a time.
///
/// **Which classes.** Each class, interface, enum, record or annotation type of the Java files of the run that has
/// a qualified name (see `stau.metro.run.FileElements#classes`), nested ones before the class that contains them:
/// anonymous and local classes and type parameters have no row. The same classes reach the measures of
/// [MetricLevel#CLASS] and of [MetricLevel#INTERFACE] metrics, so the measure decides which of them get a value (for
/// example, only concrete classes, or only interfaces).
@FunctionalInterface
public non-sealed interface ClassMeasure extends MetricComputation {

    /// Measures one class: reports its value to `out`, or nothing if it has none.
    ///
    /// Called once per class, on the thread of the run, inside the read action of the traversal and under the
    /// progress indicator of the run. If it throws, the metric measures no more classes of that file.
    ///
    /// Cancellation is checked by the runner before each metric of each file, not between classes, so a measure
    /// stops the run only through the PSI calls it makes, which throw `ProcessCanceledException` when the run is
    /// cancelled (the user cancels, the scope is no longer valid, the project closes) and when a write action
    /// interrupts the read action, which then measures the file again. A measure must let that exception, like any
    /// `ControlFlowException`, reach the runner: it ends the run or starts the file again instead of dropping the
    /// metric.
    ///
    /// @param aClass  a valid class of the file in progress, with a qualified name; never `null`
    /// @param context the context of the run, for its shared inputs; never `null`
    /// @param out     where to report the value, only during this call; never `null`
    void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out);
}
