package stau.metro.ui.profile;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.catalog.AspectSelection;

/**
 * The user object of a group node of the metrics tree: a level, or a quality aspect when {@code aspect} is set.
 */
record MetricTreeGroup(@NotNull @Nls String label, @Nullable AspectSelection aspect) {

    // TreeSpeedSearch matches the text of the user object
    @Override
    public @NotNull String toString() {
        return label;
    }
}
