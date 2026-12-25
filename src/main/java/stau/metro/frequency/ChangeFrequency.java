package stau.metro.frequency;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.HotSpot;

import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/// How often the hot spots of a run change: the commits that changed the file of each one since a date. It depends on
/// the history and on the day, not on the code, so it is kept apart from the hot spots, which the quality gate and the
/// baseline read. Immutable, and without PSI.
///
/// @param since    the day the commits are counted from, null when nothing was counted
/// @param commits  by level and element; an element without a count is missing
/// @param problems why some hot spots have no count, in plain text and in the language of the plugin
public record ChangeFrequency(@Nullable LocalDate since, @NotNull Map<MetricLevel, Map<String, Integer>> commits,
                              @NotNull List<String> problems) {

    /// Nothing counted, and nothing to say about it.
    public static final ChangeFrequency NONE = new ChangeFrequency(null, Map.of(), List.of());

    public ChangeFrequency {
        final Map<MetricLevel, Map<String, Integer>> copy = new EnumMap<>(MetricLevel.class);
        commits.forEach((level, elements) -> {
            if (!elements.isEmpty()) {
                copy.put(level, Map.copyOf(elements));
            }
        });
        commits = Map.copyOf(copy);
        problems = List.copyOf(problems);
    }

    /// @return whether no hot spot has a count
    public boolean isEmpty() {
        return commits.isEmpty();
    }

    /// @return the commits that changed the file of the hot spot, null when they were not counted
    public @Nullable Integer commitsOf(@NotNull HotSpot hotSpot) {
        return commits.getOrDefault(hotSpot.level(), Map.of()).get(hotSpot.element());
    }

    /// @return the excess of the hot spot ([HotSpot#maxExcess]) multiplied by the commits that changed its file, 0 for
    ///         a file that none changed even if the excess is infinite; null when they were not counted
    public @Nullable Double priorityOf(@NotNull HotSpot hotSpot) {
        final Integer count = commitsOf(hotSpot);
        if (count == null) {
            return null;
        }
        return count == 0 ? 0.0 : hotSpot.maxExcess() * count;
    }
}
