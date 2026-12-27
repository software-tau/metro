package stau.metro.ui.map;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/// What the colors of the map mean: a scale, or colors with a name each, or both.
///
/// @param scale   the scale from the lowest value to the highest one; null when the colors are zones
/// @param entries the colors with a name, after the scale
public record MapLegend(@Nullable Scale scale, @NotNull List<Entry> entries) {

    public MapLegend {
        entries = List.copyOf(entries);
    }

    /// A color and its meaning.
    ///
    /// @param detail what its tooltip adds, null for nothing
    public record Entry(@NotNull MapFill fill, @NotNull @Nls String text, @Nullable @Nls String detail) {
    }

    /// The colors in a row, with the real ends of the values beside them.
    ///
    /// @param low   the lowest value
    /// @param steps the colors used, from the lowest to the highest, each with the values it has
    /// @param high  the highest value; empty when every value is the same
    public record Scale(@NotNull @Nls String low, @NotNull List<Entry> steps, @NotNull @Nls String high) {

        public Scale {
            steps = List.copyOf(steps);
        }
    }
}
