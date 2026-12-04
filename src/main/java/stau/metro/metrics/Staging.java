package stau.metro.metrics;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/// The state that an accumulator keeps across the steps of a run, staged so that a step can run again: what the step in
/// progress changes is kept apart, [#commit] makes it part of the state once the step completes, and [#rollback] drops
/// it when a write action has interrupted the step (see `stau.metro.core.RunAccumulator`). Each part of the state is
/// created here: a number ([#count]), a set ([#set]), counts per key ([#counts]) or highest values per key ([#maxima]). A read sees the committed state
/// and the step in progress together, so a caller that never commits nor rolls back (a test that drives an
/// accumulator) sees every change.
///
/// Not thread-safe: the steps of a run come from its single thread.
public final class Staging {

    /// A part of the staged state.
    interface Part {

        void commit();

        void rollback();
    }

    private final List<Part> parts = new ArrayList<>();

    /// A new number, 0.
    public @NotNull StagedCount count() {
        return add(new StagedCount());
    }

    /// A new set, empty, that keeps the order in which its elements were first added.
    public <T> @NotNull StagedSet<T> set() {
        return add(new StagedSet<>());
    }

    /// New counts per key, all 0.
    public <K> @NotNull CountsByKey<K> counts() {
        return add(new CountsByKey<>());
    }

    /// New highest values per key, all 0.
    public <K> @NotNull MaximaByKey<K> maxima() {
        return add(new MaximaByKey<>());
    }

    /// Makes what the step in progress changed part of the state.
    public void commit() {
        for (final Part part : parts) {
            part.commit();
        }
    }

    /// Drops what the step in progress changed: the state is the one of the last [#commit].
    public void rollback() {
        for (final Part part : parts) {
            part.rollback();
        }
    }

    private <P extends Part> P add(P part) {
        parts.add(part);
        return part;
    }
}
