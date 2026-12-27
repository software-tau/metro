package stau.metro.hotspots;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;

import java.util.List;

/// A row of the Summary that may have others inside: a class with its methods ([HotSpotGroup]) or, grouped by package, a
/// package or a module with its hot spots ([HotSpotSection]).
public sealed interface HotSpotEntry permits HotSpotGroup, HotSpotSection {

    @NotNull MetricLevel level();

    /// The key of the element in the results.
    @NotNull String element();

    /// The element when it is a hot spot itself and is shown; `null` when it is there only for what it has inside.
    @Nullable HotSpot hotSpot();

    /// The hot spots inside at any depth, without the element itself.
    @NotNull List<HotSpot> inside();
}
