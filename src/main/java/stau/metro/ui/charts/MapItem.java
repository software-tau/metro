package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.ui.results.ChartElement;

/// One rectangle of the map.
///
/// @param shortName the name without its package, what the rectangle shows
/// @param lines     its own lines: the weight of the rectangle
record MapItem(@NotNull ChartElement element, @NotNull String shortName, int lines, @NotNull MapFill fill)
        implements MapNode {
}
