package stau.metro.hotspots;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;

import java.util.List;

/**
 * A row of the Summary: an element and, for a class or an interface, its methods beyond a threshold.
 *
 * @param hotSpot       the element when it is a hot spot itself; null for a class listed only for its methods
 * @param methods       worst first; empty for an element without methods beyond a threshold
 * @param hiddenMethods how many more methods beyond a threshold the class has, which the filters of the Summary hide
 * @param itselfHidden  whether the class is a hot spot too but the filters hide it: it is listed for its methods
 */
public record HotSpotGroup(@NotNull MetricLevel level, @NotNull String element, @Nullable HotSpot hotSpot,
                           @NotNull List<HotSpot> methods, int hiddenMethods, boolean itselfHidden)
        implements HotSpotEntry {

    /** A group of which nothing is hidden */
    public HotSpotGroup(@NotNull MetricLevel level, @NotNull String element, @Nullable HotSpot hotSpot,
                        @NotNull List<HotSpot> methods) {
        this(level, element, hotSpot, methods, 0, false);
    }

    @Override
    public @NotNull List<HotSpot> inside() {
        return methods;
    }
}
