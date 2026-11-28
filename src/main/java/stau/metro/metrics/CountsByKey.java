package stau.metro.metrics;

import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/// A count of occurrences for each key (0 for a key never added).
public final class CountsByKey<K> {

    private final Map<K, Integer> counts = new HashMap<>();

    public Set<K> keys() {
        return new HashSet<>(counts.keySet());
    }

    public void add(@NotNull K key, int increment) {
        counts.merge(key, increment, Integer::sum);
    }

    public void increment(@NotNull K key) {
        add(key, 1);
    }

    public int get(K key) {
        return counts.getOrDefault(key, 0);
    }
}
