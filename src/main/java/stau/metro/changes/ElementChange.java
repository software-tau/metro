package stau.metro.changes;

import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.editor.FileMetrics;
import stau.metro.editor.MeasuredElement;

import java.util.List;

/// An element whose values got worse or better with the changes, or a new one beyond a threshold.
///
/// @param kind    what happened to it
/// @param element the element after the changes
/// @param before  the element before them, perhaps with another name or in another file; `null` for a new one
/// @param values  the values that changed and matter: the worse ones, the worst first, and then the better ones
/// @param file    the file that it is in
/// @param metrics the file as it was compared, to explain and accept its values
public record ElementChange(@NotNull Kind kind, @NotNull MeasuredElement element, @Nullable MeasuredElement before,
                            @NotNull List<ValueChange> values, @NotNull VirtualFile file,
                            @NotNull FileMetrics metrics) {

    /// The kinds, in the order in which they matter.
    public enum Kind {
        /// It was there, and some value went beyond a threshold or further beyond it.
        WORSE,
        /// It was not there, and some value is beyond a threshold.
        NEW,
        /// Some value that was beyond a threshold is better, and none is worse.
        BETTER
    }

    /// Whether the change has another name, or is in another class, than the element had before.
    public boolean isRenamed() {
        return before != null && !before.key().equals(element.key());
    }
}
