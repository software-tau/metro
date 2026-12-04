package stau.metro.metrics;

import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/// A count of occurrences for each key (0 for a key never added), part of the state of an accumulator: created by a
/// [Staging], what the step in progress adds counts at once but is dropped by a rollback.
public final class CountsByKey<K> implements Staging.Part {

    private final Map<K, Integer> counts = new HashMap<>();
    // what the step in progress added, apart until it commits
    private final Map<K, Integer> pending = new HashMap<>();

    CountsByKey() {
    }

    /// Every key added, even with an increment of 0.
    public Set<K> keys() {
        final Set<K> keys = new HashSet<>(counts.keySet());
        keys.addAll(pending.keySet());
        return keys;
    }

    public void add(@NotNull K key, int increment) {
        pending.merge(key, increment, Integer::sum);
    }

    public void increment(@NotNull K key) {
        add(key, 1);
    }

    public int get(K key) {
        return counts.getOrDefault(key, 0) + pending.getOrDefault(key, 0);
    }

    @Override
    public void commit() {
        if (!pending.isEmpty()) {
            pending.forEach((key, increment) -> counts.merge(key, increment, Integer::sum));
            pending.clear();
        }
    }

    @Override
    public void rollback() {
        pending.clear();
    }
}
