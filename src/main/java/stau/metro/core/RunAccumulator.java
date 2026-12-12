package stau.metro.core;

import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;

/// A metric computed over the whole run: [#start], then [#processFile] for every file of the run, then [#finish],
/// which reports the values. Each call is a step of the run, inside a smart-mode read action that yields to write
/// actions (see [MetricComputation]).
///
/// **Steps that run again.** A write action that comes while a step is in progress interrupts it (with a
/// `ProcessCanceledException` from a PSI call), and once the write is done the step runs again from its start, on the
/// same instance. So that nothing is counted twice, what `start` or `processFile` changes in the state of the
/// accumulator stays apart until the step completes: then the run calls [#commit]; before it runs a step again it
/// calls [#rollback], which drops what the interrupted attempt changed. `finish` must not change the state at all: it
/// may run more than once, and only the values of the attempt that completes reach the run.
public non-sealed interface RunAccumulator extends MetricComputation {

    void start(@NotNull RunContext context);

    void processFile(@NotNull PsiFile file);

    void finish(@NotNull ResultSink sink);

    /// Keeps, as part of the run, what the step that has just completed ([#start] or [#processFile]) changed. Called
    /// in the read action of the step, after it, where nothing can interrupt it. Nothing by default, for an
    /// accumulator that keeps no state between steps.
    default void commit() {
    }

    /// Drops what [#start] or [#processFile] changed since the last [#commit]: that step was interrupted, and the run
    /// is about to run it again (or the next step, if the write action removed the file). Called in the read action of
    /// that step, before it. Also called right after the commit of a step that threw: it then drops nothing of the
    /// state, which keeps what the step did before it failed, only what an accumulator keeps for a walk that the
    /// failure may have cut. Nothing by default.
    default void rollback() {
    }
}
