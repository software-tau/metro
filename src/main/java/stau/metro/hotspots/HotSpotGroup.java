package stau.metro.hotspots;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;

import java.util.List;

/**
 * A row of the first level of the Summary: an element and, for a class or an interface, its methods beyond a
 * threshold.
 *
 * @param hotSpot the element when it is a hot spot itself; null for a class listed only for its methods
 * @param methods worst first; empty for an element without methods beyond a threshold
 */
public record HotSpotGroup(@NotNull MetricLevel level, @NotNull String element, @Nullable HotSpot hotSpot,
                           @NotNull List<HotSpot> methods) {
}
