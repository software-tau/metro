package stau.metro.core;

/// How a metric is computed, created by [Metric#createComputation] once per run: a [MethodMeasure] measures one
/// method at a time, a [ClassMeasure] one class at a time, a [RunAccumulator] sees every file of the run and reports
/// at the end. `stau.metro.run.MetricPass` takes one metric through a run and tells the forms apart with an
/// exhaustive `switch`.
///
/// - [MethodMeasure] and [ClassMeasure]: each call to `measure` runs inside the read action of the traversal, which
///   is a blocking, smart-mode read action with the documents committed.
/// - [RunAccumulator]: `start` and `finish` run in a smart-mode read action (they wait for indexing);
///   `processFile` runs inside the read action of the traversal, as the measures do.
///
/// Cancellation is checked by the runner before each metric of each file, and before each of the steps outside
/// the traversal. Inside a call it takes effect only through the PSI calls of the computation, which throw
/// `ProcessCanceledException` when the run is cancelled (the user cancels, the scope is no longer valid, the
/// project closes); a form must not swallow it. The read actions are blocking: a pending write action waits for
/// the file in progress.
///
/// All the forms are called on the single thread of the run, and an instance lives for one run only: it may keep
/// data of the file in progress, never of earlier files unless it is an accumulator. A `RuntimeException` (or a
/// deep recursion or a missing class) thrown by a form drops only its metric, for the rest of the file or of the run;
/// a cancellation is rethrown and an `Error` of any other kind ends the run (see `MetricsRunner`).
public sealed interface MetricComputation permits MethodMeasure, ClassMeasure, RunAccumulator {
}
