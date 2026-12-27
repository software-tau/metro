package stau.metro.ui.map;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.MetricLevel;

/// An element of the results that the map can draw.
///
/// @param name the key of its row in the results
public record MapElement(@NotNull MetricLevel level, @NotNull String name) {
}
