package stau.metro.ui.map;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/// Something the map can be colored by, an item of Color by.
///
/// @param id    what tells it apart from the others, the same in the next results
/// @param title its text in the list
/// @param group the title of the group of the list it is in, null for the first items
public record MapColorChoice(@NonNls @NotNull String id, @NotNull @Nls String title, @Nullable @Nls String group) {
}
