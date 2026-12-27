package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/// Where a directory is in its Git repository, for the exports whose readers look for the files from the root of the
/// repository: the links of the summary in Markdown ([FileLinks]), the SARIF log and the
/// report of GitLab Code Quality.
final class RepositoryPath {

    @NonNls
    private static final String DOT_GIT = ".git";

    private RepositoryPath() {
    }

    /// @return the path of the directory from the root of its repository, with `/` between the directories, empty when
    ///         it is the root; `null` when it does not exist or is not in a Git working tree: the directory itself or
    ///         the nearest one above it with a `.git` (a directory, or a file in a linked worktree or a submodule), as
    ///         the CI command finds the repository of `--changed-since`
    static @Nullable String of(@NotNull Path directory) {
        // The search for .git mirrors GitChangedFilesProvider.rootOf: the Git plugin is optional, so this class, which
        // the command uses with or without it, cannot call that one
        final Path real;
        try {
            real = directory.toRealPath();
        } catch (IOException e) {
            return null;
        }
        for (Path path = real; path != null; path = path.getParent()) {
            if (Files.exists(path.resolve(DOT_GIT))) {
                final StringBuilder relative = new StringBuilder();
                for (Path name : path.relativize(real)) {
                    if (!name.toString().isEmpty()) {
                        relative.append(relative.isEmpty() ? "" : "/").append(name);
                    }
                }
                return relative.toString();
            }
        }
        return null;
    }
}
