package stau.metro.hotspots;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.run.MetricsRun;
import stau.metro.run.RowKeys;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Puts the methods beyond a threshold under their class, told by the keys of the rows, without PSI. */
public final class HotSpotGroups {

    private record Key(MetricLevel level, String element) {
    }

    // A group while it is being filled
    private static final class Builder {
        private final Key key;
        private HotSpot hotSpot;
        private final List<HotSpot> methods = new ArrayList<>();

        private Builder(Key key) {
            this.key = key;
        }
    }

    private HotSpotGroups() {
    }

    /** @return the classes and interfaces measured by the run, by key; a key in both levels is a class */
    public static @NotNull Map<String, MetricLevel> typesOf(@NotNull MetricsRun run) {
        final Map<String, MetricLevel> types = new HashMap<>();
        for (String element : run.getResults(MetricLevel.INTERFACE).getMeasuredObjects()) {
            types.put(element, MetricLevel.INTERFACE);
        }
        for (String element : run.getResults(MetricLevel.CLASS).getMeasuredObjects()) {
            types.put(element, MetricLevel.CLASS);
        }
        return types;
    }

    /**
     * @return the longest prefix of the key that is one of the types and is followed by '.' or '$', looked for
     * before the first '(' of the key; null when there is none. The key of a method with a qualifier
     * ({@link RowKeys}) looks for a type with the same qualifier: {@code p.A.m() [app]} is in {@code p.A [app]}; a
     * method whose key has none is not in a type whose key has one.
     */
    public static @Nullable String ownerOf(@NotNull String methodKey, @NotNull Set<String> types) {
        if (types.isEmpty()) {
            return null;
        }
        final String plain = RowKeys.plain(methodKey);
        final String qualifier = RowKeys.qualifierOf(methodKey);
        final int parenthesis = plain.indexOf('(');
        final int end = parenthesis < 0 ? plain.length() : parenthesis;
        for (int i = end - 1; i > 0; i--) {
            final char c = plain.charAt(i);
            if (c == '.' || c == '$') {
                final String owner = plain.substring(0, i) + qualifier;
                if (types.contains(owner)) {
                    return owner;
                }
            }
        }
        return null;
    }

    /**
     * @return the key without its owner and the '.' after it, and without the qualifier they share; a '$' is kept:
     * "sign(Request)", "$1.m()"
     */
    public static @NotNull String nameIn(@NotNull String methodKey, @NotNull String owner) {
        final String rest = RowKeys.plain(methodKey).substring(RowKeys.plain(owner).length());
        return rest.startsWith(".") ? rest.substring(1) : rest;
    }

    /**
     * @param hotSpots worst first, as HotSpotReport gives them
     * @param types    the classes and interfaces of the run; empty for a flat list
     * @return the groups in the order of their first member, each with its methods in the order given
     */
    public static @NotNull List<HotSpotGroup> group(@NotNull List<HotSpot> hotSpots,
                                                    @NotNull Map<String, MetricLevel> types) {
        final Map<Key, Builder> builders = new LinkedHashMap<>();
        for (HotSpot hotSpot : hotSpots) {
            final String owner = hotSpot.level() == MetricLevel.METHOD
                    ? ownerOf(hotSpot.element(), types.keySet()) : null;
            if (owner != null) {
                final Key key = new Key(types.get(owner), owner);
                builders.computeIfAbsent(key, Builder::new).methods.add(hotSpot);
            } else {
                final Key key = new Key(hotSpot.level(), hotSpot.element());
                builders.computeIfAbsent(key, Builder::new).hotSpot = hotSpot;
            }
        }
        final List<HotSpotGroup> groups = new ArrayList<>(builders.size());
        for (Builder builder : builders.values()) {
            groups.add(new HotSpotGroup(builder.key.level(), builder.key.element(), builder.hotSpot,
                    List.copyOf(builder.methods)));
        }
        return List.copyOf(groups);
    }
}
