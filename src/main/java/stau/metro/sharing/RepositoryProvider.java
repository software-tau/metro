package stau.metro.sharing;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/// What the plugin has to know of the repository of a project to help share its files: where it is, where it is
/// published and which of its rules ignores a file. The implementation is registered by an optional descriptor that
/// depends on the plugin of the version control system: without it there is no provider, and the plugin says nothing
/// of ignored files.
public interface RepositoryProvider {

    ExtensionPointName<RepositoryProvider> EP_NAME = ExtensionPointName.create("stau.metro.repositoryProvider");

    /// The addresses of the remotes of the repositories of the project, those of `origin` first. Cheap, and safe to
    /// call in the EDT: none until the IDE has read the repositories.
    @NotNull List<@NonNls String> remoteUrls(@NotNull Project project);

    /// The root of the innermost repository that a file or directory is in, or `null` if it is in none. The file does
    /// not have to exist. Reads the disk, so not in the EDT.
    @Nullable Path repositoryOf(@NotNull Path file);

    /// The rule that makes the version control system ignore a file, or `null` if it does not ignore it: no rule
    /// does, the file is already under version control, or it is in no repository. The file does not have to exist.
    /// Runs the version control system, so neither in the EDT nor in a read action.
    ///
    /// @throws IOException if it could not be asked, with what it said
    @Nullable IgnoreRule ignoreRuleOf(@NotNull Project project, @NotNull Path file) throws IOException;
}
