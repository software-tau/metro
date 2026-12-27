package stau.metro.ui.map;

import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/// The results that the map draws. They do not change: other results are another source.
public interface MapSource {

    /// @return what the map can be colored by, the first one by default; none when the results have no element with
    ///         code. In the EDT.
    @NotNull List<MapColorChoice> choices();

    /// Works out the colors of the map. Off the EDT, without a read action.
    ///
    /// @param choice one of the [#choices]
    /// @throws MapException when they cannot be worked out, with why
    @NotNull MapColoring coloring(@NotNull MapColorChoice choice) throws MapException;

    /// @return what finds the code of an element; null when the results do not keep it, as those of a snapshot. In any
    ///         thread.
    @Nullable SmartPsiElementPointer<?> pointerOf(@NotNull MapElement element);
}
