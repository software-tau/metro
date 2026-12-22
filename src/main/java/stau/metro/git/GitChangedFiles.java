package stau.metro.git;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import git4idea.commands.Git;
import git4idea.commands.GitCommand;
import git4idea.commands.GitCommandResult;
import git4idea.commands.GitLineHandler;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.scope.ChangedFilesException;

import java.util.LinkedHashSet;
import java.util.Set;

/// The paths of one repository that changed with respect to a reference, as Git reports them. Runs Git commands, so
/// not in the EDT.
final class GitChangedFiles {

    private GitChangedFiles() {
    }

    /// The commit a branch, tag or commit name stands for in the repository, or `null` if there is none.
    ///
    /// @throws ChangedFilesException if the name cannot be a reference (it would be read as an option) or Git failed
    static @Nullable String resolve(@NotNull Project project, @NotNull VirtualFile root, @NotNull String reference) {
        if (reference.isBlank() || reference.startsWith("-") || reference.chars().anyMatch(Character::isISOControl)) {
            throw new ChangedFilesException(MetroBundle.message("scope.changed-files.invalid-reference", reference));
        }
        final GitCommandResult result = run(project, root, GitCommand.REV_PARSE,
                "--verify", "--quiet", reference + "^{commit}");
        // --quiet: a name that is no commit is an exit code 1 without a message
        if (!result.success()) {
            if (result.getExitCode() == 1 && result.getErrorOutput().isEmpty()) {
                return null;
            }
            throw failed(root, result);
        }
        final String hash = result.getOutputAsJoinedString().trim();
        return hash.isEmpty() ? null : hash;
    }

    /// Checks that `base` and the current commit have a commit in common, which `changedPaths` needs to tell what
    /// changed on this branch. They have none if their histories are unrelated, as the ones of a `gh-pages` branch, or
    /// if the repository is a shallow clone that does not go back to the commit where the branch left `base`. Nothing
    /// to check in a repository without a current commit.
    ///
    /// @param reference the name the user gave, for the message
    /// @param base      the commit it stands for, as `resolve` returned it
    /// @throws ChangedFilesException with the reason [ChangedFilesException.Reason#NO_COMMON_HISTORY] or
    ///                               [ChangedFilesException.Reason#SHALLOW_CLONE] if there is no commit in common; with
    ///                               the reason [ChangedFilesException.Reason#OTHER] if Git failed
    static void requireCommonHistory(@NotNull Project project, @NotNull VirtualFile root, @NotNull String reference,
                                     @NotNull String base) {
        if (!hasHead(project, root)) {
            return;
        }
        final GitCommandResult result = run(project, root, GitCommand.MERGE_BASE, base, "HEAD");
        if (result.success()) {
            return;
        }
        // Exit code 1 without a message is Git saying there is no commit in common; anything else is a failure
        if (result.getExitCode() != 1 || !result.getErrorOutput().isEmpty()) {
            throw failed(root, result);
        }
        // A process killed because the run was cancelled may end the same way: that is no answer about the history
        ProgressManager.checkCanceled();
        if (isShallow(project, root)) {
            throw new ChangedFilesException(ChangedFilesException.Reason.SHALLOW_CLONE,
                    MetroBundle.message("scope.changed-files.shallow", reference, root.getPath()));
        }
        throw new ChangedFilesException(ChangedFilesException.Reason.NO_COMMON_HISTORY,
                MetroBundle.message("scope.changed-files.no-common-history", reference, root.getPath()));
    }

    /// The paths, relative to the root of the repository, of the files that changed since `base` and the current
    /// branch diverged, plus the ones changed in the working tree or the index and the ones not tracked (and not
    /// ignored). Deleted files are left out.
    ///
    /// @param base the commit to compare with, or `null` to list only what is not committed
    static @NotNull Set<String> changedPaths(@NotNull Project project, @NotNull VirtualFile root, @Nullable String base) {
        final Set<String> paths = new LinkedHashSet<>();
        if (hasHead(project, root)) {
            if (base != null) {
                // three dots: what changed on this branch since it left the base, not what changed on the base since
                addPaths(paths, run(project, root, GitCommand.DIFF,
                        "--name-only", "-z", "--diff-filter=d", base + "...HEAD", "--"), root);
            }
            addPaths(paths, run(project, root, GitCommand.DIFF,
                    "--name-only", "-z", "--diff-filter=d", "HEAD", "--"), root);
        }
        addPaths(paths, run(project, root, GitCommand.LS_FILES, "--others", "--exclude-standard", "-z"), root);
        return paths;
    }

    /// Whether the repository is a shallow clone, which lacks the history before some commits and, when it was cloned
    /// with a single branch, the other branches. A Git that cannot tell is taken as saying no.
    static boolean isShallow(@NotNull Project project, @NotNull VirtualFile root) {
        final GitCommandResult shallow = run(project, root, GitCommand.REV_PARSE, "--is-shallow-repository");
        // A Git that does not know the option answers with the option itself, which is not "true"
        return shallow.success() && "true".equals(shallow.getOutputAsJoinedString().trim());
    }

    // A repository with no commit has no HEAD to compare with
    private static boolean hasHead(Project project, VirtualFile root) {
        return run(project, root, GitCommand.REV_PARSE, "--verify", "--quiet", "HEAD^{commit}").success();
    }

    private static void addPaths(Set<String> paths, GitCommandResult result, VirtualFile root) {
        if (!result.success()) {
            throw failed(root, result);
        }
        // -z: names are separated by NUL and never quoted, whatever characters they have
        for (String path : String.join("\n", result.getOutput()).split("\0")) {
            if (!path.isEmpty()) {
                paths.add(path);
            }
        }
    }

    /// Runs a command in the repository, without showing it in the Git console.
    static GitCommandResult run(Project project, VirtualFile root, GitCommand command, String... parameters) {
        final GitLineHandler handler = new GitLineHandler(project, root, command);
        handler.setSilent(true);
        handler.addParameters(parameters);
        return Git.getInstance().runCommand(handler);
    }

    /// The failure of a command, with what Git said.
    static ChangedFilesException failed(VirtualFile root, GitCommandResult result) {
        final String details = result.getErrorOutputAsJoinedString();
        return new ChangedFilesException(MetroBundle.message("scope.changed-files.git-failed", root.getPath(),
                details.isBlank() ? String.valueOf(result.getExitCode()) : details));
    }
}
