package stau.metro.scope;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/// Lists the files of a project that changed with respect to a reference (a branch or a commit), and offers the
/// references to choose from. The implementation is registered by an optional descriptor that depends on the plugin of
/// the version control system: without it there is no provider, and the "Files changed since" scope does not appear.
public interface ChangedFilesProvider {

    ExtensionPointName<ChangedFilesProvider> EP_NAME = ExtensionPointName.create("stau.metro.changedFilesProvider");

    /// Whether the project uses this version control system. Cheap, and safe to call in the EDT.
    boolean isAvailable(@NotNull Project project);

    /// The references the user can choose from, the default one first. Cheap, and safe to call in the EDT; empty when
    /// the project is not [available][#isAvailable].
    @NotNull List<String> suggestedReferences(@NotNull Project project);

    /// The files that changed since `reference` was forked from the current branch, plus the ones changed or created
    /// and not yet committed. Deleted files are not listed. Runs the version control system, so not in the EDT.
    ///
    /// @throws ChangedFilesException if the reference does not exist, has no history in common with the current commit
    ///         (see [ChangedFilesException#getReason()]) or the system failed
    @NotNull List<VirtualFile> changedFiles(@NotNull Project project, @NotNull String reference);

    /// Whether the project uses this version control system, or `directory` is in a repository of it that the project
    /// may not know yet. Reads the file system, so not in the EDT.
    default boolean isAvailable(@NotNull Project project, @NotNull VirtualFile directory) {
        return isAvailable(project);
    }

    /// As [#changedFiles(Project, String)], with the repository that `directory` is in counted as one of the project
    /// even if the project does not list it. The command line measures a project as soon as it is open, when the IDE
    /// may not have registered its repositories yet, or never does (a checkout without `.idea/vcs.xml`).
    ///
    /// @throws ChangedFilesException as [#changedFiles(Project, String)] does
    default @NotNull List<VirtualFile> changedFiles(@NotNull Project project, @NotNull String reference,
                                                    @NotNull VirtualFile directory) {
        return changedFiles(project, reference);
    }
}
