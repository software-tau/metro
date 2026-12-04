package stau.metro.metrics;

import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;

/// The highest value offered for each key (0 for a key never offered, which is also the lowest value a key can have),
/// part of the state of an accumulator: created by a [Staging], what the step in progress offers counts at once but is
/// dropped by a rollback. Values are not negative.
public final class MaximaByKey<K> implements Staging.Part {

    private final Map<K, Integer> maxima = new HashMap<>();
    // what the step in progress offered, apart until it commits
    private final Map<K, Integer> pending = new HashMap<>();

    MaximaByKey() {
    }

    /// Keeps the value if it is higher than the one the key has.
    public void offer(@NotNull K key, int value) {
        pending.merge(key, value, Math::max);
    }

    public int get(K key) {
        return Math.max(maxima.getOrDefault(key, 0), pending.getOrDefault(key, 0));
    }

    @Override
    public void commit() {
        if (!pending.isEmpty()) {
            pending.forEach((key, value) -> maxima.merge(key, value, Math::max));
            pending.clear();
        }
    }

    @Override
    public void rollback() {
        pending.clear();
    }
}
