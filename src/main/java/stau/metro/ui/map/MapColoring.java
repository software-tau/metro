package stau.metro.ui.map;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/// What the map is colored by, worked out for all its elements.
///
/// @param title    what it is, for the export and a screen reader: "Hot spots", "Cyclomatic Complexity (v(G))"
/// @param elements what the elements are, in plural: "Classes and interfaces"
/// @param byFile   whether the elements of a package are grouped by their file, as methods are
/// @param fills    the color of every element of the map
/// @param legend   what the colors mean
/// @param value    the short text of an element that its rectangle shows below its name; null for none
/// @param details  what is said of an element besides its name and its lines
/// @param note     what the map does not show, null when it shows everything
public record MapColoring(@NotNull @Nls String title, @NotNull @Nls String elements, boolean byFile,
                          @NotNull Map<MapElement, MapFill> fills, @NotNull MapLegend legend,
                          @NotNull Function<@NotNull MapElement, @Nullable String> value,
                          @NotNull Function<@NotNull MapElement, @NotNull List<String>> details,
                          @Nullable @Nls String note) {

    @NotNull MapFill fillOf(@NotNull MapElement element) {
        return fills.getOrDefault(element, MapFill.NO_VALUE);
    }

    /// @return whether the colors are the zones of the thresholds
    boolean hasZones() {
        return legend.scale() == null;
    }
}
