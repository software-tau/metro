package stau.metro.ui.map;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;

/// Why the map cannot be colored, in the words the user reads.
public final class MapException extends Exception {

    public MapException(@NotNull @Nls String message) {
        super(message);
    }
}
