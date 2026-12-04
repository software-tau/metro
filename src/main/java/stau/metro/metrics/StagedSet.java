package stau.metro.metrics;

import org.jetbrains.annotations.NotNull;

import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Stream;

/// A set that an accumulator adds to across the steps of a run, part of a [Staging]: an element added by the step in
/// progress is in the set at once but is dropped by a rollback. It iterates in the order in which its elements were
/// first added, as a `LinkedHashSet` does.
public final class StagedSet<T> implements Staging.Part, Iterable<T> {

    private final Set<T> committed = new LinkedHashSet<>();
    private final Set<T> pending = new LinkedHashSet<>();

    StagedSet() {
    }

    /// Adds the element if it is not in the set yet.
    ///
    /// @return whether it was added: `false` if it was in the set already
    public boolean add(@NotNull T element) {
        return !committed.contains(element) && pending.add(element);
    }

    public boolean contains(@NotNull T element) {
        return committed.contains(element) || pending.contains(element);
    }

    public int size() {
        return committed.size() + pending.size();
    }

    @Override
    public @NotNull Iterator<T> iterator() {
        return Stream.concat(committed.stream(), pending.stream()).iterator();
    }

    @Override
    public void commit() {
        committed.addAll(pending);
        pending.clear();
    }

    @Override
    public void rollback() {
        pending.clear();
    }
}
