package stau.metro.changes;

import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/// A file whose content changed, with its two versions, whatever version control system tells it.
///
/// @param file   the file as it is in the working copy, or `null` if it was deleted
/// @param name   the name of the file before the change, or that of `file` if it is new: what tells its language
/// @param before the content before the change, or `null` for a new file; with `\n` between its lines
/// @param after  the content after the change when it is not the one that the IDE has for `file`, as in a commit of
///               some of its lines only; `null` to take that one, with the edits that are not saved
/// @param inConflict whether the file has conflicts that are not resolved: it cannot be compared, as it is neither of
///               the two sides, but whoever tells what the changes did has to say so
public record ChangedText(@Nullable VirtualFile file, @NotNull @NonNls String name, @Nullable String before,
                          @Nullable String after, boolean inConflict) {

    public ChangedText(@Nullable VirtualFile file, @NotNull @NonNls String name, @Nullable String before,
                       @Nullable String after) {
        this(file, name, before, after, false);
    }

    /// A file with conflicts that are not resolved.
    public static @NotNull ChangedText inConflict(@NotNull VirtualFile file) {
        return new ChangedText(file, file.getName(), null, null, true);
    }
}
