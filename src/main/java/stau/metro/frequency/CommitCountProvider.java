package stau.metro.frequency;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;

import java.time.LocalDate;
import java.util.Collection;

/// Counts the commits that changed the files of a project. The implementation is registered by an optional descriptor
/// that depends on the plugin of the version control system: without it there is no provider, and the Summary does not
/// show how often the hot spots change.
public interface CommitCountProvider {

    ExtensionPointName<CommitCountProvider> EP_NAME = ExtensionPointName.create("stau.metro.commitCountProvider");

    /// Whether the project uses this version control system. Cheap, and safe to call in the EDT.
    boolean isAvailable(@NotNull Project project);

    /// The commits of the current branch that changed each file since the start of a day, without the merges. Runs the
    /// version control system, so neither in the EDT nor in a read action. It never downloads anything.
    ///
    /// @return the count of every file that is in a repository of the project whose history can be counted, 0 for one
    ///         that no commit changed; and why the others that are in a repository have none
    @NotNull CommitCounts count(@NotNull Project project, @NotNull Collection<VirtualFile> files,
                                @NotNull LocalDate since);
}
