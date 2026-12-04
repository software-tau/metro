package stau.metro.core;

import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;

/// A metric of methods computed one method at a time.
///
/// **Which methods.** Each method of the Java files of the run that is not inside another method (see
/// `stau.metro.run.FileElements#methods`): abstract, interface and annotation methods and constructors included, and
/// the methods of anonymous and local classes that are not inside a method. The code of a method declared inside
/// another one is code of the outer method, so the measure of the outer one sees it if it walks the body. The
/// measure decides which of them get a value (for example, not the abstract ones).
@FunctionalInterface
public non-sealed interface MethodMeasure extends MetricComputation {

    /// Measures one method: reports its value to `out`, or nothing if it has none.
    ///
    /// Called once per method, in document order, on the thread of the run, inside the read action of the
    /// traversal and under the progress indicator of the run. If it throws, the metric measures no more methods of
    /// that file.
    ///
    /// Cancellation is checked by the runner before each metric of each file, not between methods, so a measure
    /// stops the run only through the PSI calls it makes, which throw `ProcessCanceledException` when the run is
    /// cancelled (the user cancels, the scope is no longer valid, the project closes) and when a write action
    /// interrupts the read action, which then measures the file again. A measure must let that exception, like any
    /// `ControlFlowException`, reach the runner: it ends the run or starts the file again instead of dropping the
    /// metric.
    ///
    /// @param method  a valid method of the file in progress; never `null`
    /// @param context the context of the run, for its shared inputs; never `null`
    /// @param out     where to report the value, only during this call; never `null`
    void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out);
}
