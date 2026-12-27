package stau.metro.ui.map;

import org.jetbrains.annotations.NotNull;

/// One rectangle of the map. Its color is not here but in the [MapColoring]: the map stays as it is when it is
/// colored by something else.
///
/// @param shortName the name without its package, what the rectangle shows
/// @param lines     its own lines: the weight of the rectangle
record MapItem(@NotNull MapElement element, @NotNull String shortName, int lines) implements MapNode {
}
