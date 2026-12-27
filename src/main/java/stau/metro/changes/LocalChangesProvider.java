package stau.metro.changes;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// Tells what changed in the working copy of a project since its last commit. The implementation is registered by an
/// optional descriptor that depends on the version control support of the IDE: without it there is no provider, and what
/// compares the changes says that it needs one.
public interface LocalChangesProvider {

    ExtensionPointName<LocalChangesProvider> EP_NAME = ExtensionPointName.create("stau.metro.localChangesProvider");

    /// Whether some directory of the project is under version control. Cheap, and safe to call in the EDT.
    boolean isAvailable(@NotNull Project project);

    /// The changes of the working copy that a metric can come from: those of the Java and Kotlin files, of every
    /// changelist, with the files that are not under version control yet and are not ignored. Reads the content before
    /// each change, so neither in the EDT nor in a read action.
    ///
    /// @throws UnreadableChangeException if the content of a file before the change cannot be read
    @NotNull List<ChangedText> changes(@NotNull Project project);

    /// The files of those changes, without those deleted, in a set of its own: for who does not need their content, which
    /// takes time to read and may not be readable. Neither in the EDT nor in a read action.
    default @NotNull Set<VirtualFile> changedFiles(@NotNull Project project) {
        final Set<VirtualFile> files = new HashSet<>();
        for (final ChangedText change : changes(project)) {
            if (change.file() != null) {
                files.add(change.file());
            }
        }
        return files;
    }
}
