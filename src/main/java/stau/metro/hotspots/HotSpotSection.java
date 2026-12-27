package stau.metro.hotspots;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;

import java.util.ArrayList;
import java.util.List;

/// A row of the Summary grouped by package: a package with the hot spots declared in it, or a module with its packages.
///
/// @param level   [MetricLevel#PACKAGE] or [MetricLevel#MODULE]
/// @param element the qualified name of the package, empty for the default one, or the name of the module
/// @param hotSpot the package or the module when it is a hot spot itself
/// @param entries what is inside, in the order of the worst hot spot of each one
/// @param hidden  how many more hot spots are inside, which the filters or the chosen category hide
/// @param modules the modules of a package that is a hot spot and spans several of them, so it is in the section of none:
///                its values are those of the whole package, and each module has the part of it that it declares; empty
///                for any other row
public record HotSpotSection(@NotNull MetricLevel level, @NotNull String element, @Nullable HotSpot hotSpot,
                             @NotNull List<HotSpotEntry> entries, int hidden, @NotNull List<String> modules)
        implements HotSpotEntry {

    @Override
    public @NotNull List<HotSpot> inside() {
        final List<HotSpot> inside = new ArrayList<>();
        for (HotSpotEntry entry : entries) {
            if (entry.hotSpot() != null) {
                inside.add(entry.hotSpot());
            }
            inside.addAll(entry.inside());
        }
        return inside;
    }
}
