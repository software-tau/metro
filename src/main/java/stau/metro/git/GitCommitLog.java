package stau.metro.git;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import git4idea.commands.GitCommand;
import git4idea.commands.GitCommandResult;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.scope.ChangedFilesException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The commits of one repository that changed each of its files in a period, read from one `git log`. Runs Git commands,
/// so not in the EDT.
final class GitCommitLog {

    // What the line of a commit starts with, which no status does
    @NonNls
    private static final String COMMIT_MARK = ">";
    // The filters of the partial clones that lack only contents of files: the log needs none
    @NonNls
    private static final String BLOB_FILTER = "blob:";
    private static final String NUL = "\0";

    private GitCommitLog() {
    }

    /// The commits of the current branch since the start of a day, without the merges, by the path that each file has
    /// now, relative to the root of the repository; a file that no commit changed is missing. The commits before a
    /// rename count for the file as it is called now.
    ///
    /// @param head       the current commit
    /// @param extensions those of the files to count
    /// @throws ChangedFilesException if the repository lacks part of its history, so that the counts would be false or
    ///                               Git would have to download it, or if Git failed
    static @NotNull Map<String, Integer> commitsByPath(@NotNull Project project, @NotNull VirtualFile root,
                                                       @NotNull String head, @NotNull LocalDate since,
                                                       @NotNull Set<String> extensions) {
        if (GitChangedFiles.isShallow(project, root)) {
            throw new ChangedFilesException(ChangedFilesException.Reason.SHALLOW_CLONE,
                    MetroBundle.message("summary.commits.shallow", root.getPath()));
        }
        final List<String> filters = partialCloneFilters(project, root);
        if (!filters.stream().allMatch(filter -> filter.startsWith(BLOB_FILTER))) {
            throw new ChangedFilesException(ChangedFilesException.Reason.SHALLOW_CLONE,
                    MetroBundle.message("summary.commits.partial", root.getPath()));
        }
        final List<String> parameters = new ArrayList<>(List.of("--no-merges", "--topo-order",
                // with paths, Git would leave out the branches whose changes a merge discarded
                "--full-history", "--no-show-signature",
                // the time too: a date alone means that day at the time it is now
                "--since=" + since + "T00:00:00",
                // to tell a renamed file that changed too, Git compares contents, which a partial clone would download
                filters.isEmpty() ? "-M" : "-M100%",
                "--name-status", "-z", "--format=tformat:" + COMMIT_MARK + "%h", head, "--"));
        extensions.stream().sorted().forEach(extension -> parameters.add("*." + extension));
        final GitCommandResult result =
                GitChangedFiles.run(project, root, GitCommand.LOG, parameters.toArray(String[]::new));
        // A process killed because the count was cancelled ends as a failure
        ProgressManager.checkCanceled();
        if (!result.success()) {
            throw GitChangedFiles.failed(root, result);
        }
        return parse(String.join("\n", result.getOutput()));
    }

    /// Counts the entries of a log from the newest commit to the oldest, as `--name-status -z` writes them: a status and
    /// a path or, for a rename, the status and the old and the new path, all of them ended by NUL, after a line for each
    /// commit.
    ///
    /// The source of a rename is always a path that the commit removes, so no other entry of the commit names it: the
    /// entries can be read one by one, without telling the commits apart.
    static @NotNull Map<String, Integer> parse(@NotNull String log) {
        final Map<String, Integer> commits = new HashMap<>();
        // The path that a file has now, by one it had
        final Map<String, String> renamed = new HashMap<>();
        // The paths that some commit read so far adds
        final Set<String> added = new HashSet<>();
        final String[] tokens = log.split(NUL, -1);
        int at = 0;
        while (at < tokens.length) {
            final String status = tokens[at++].stripLeading();   // the first one of a commit comes after a line feed
            if (status.isEmpty() || status.startsWith(COMMIT_MARK)) {
                continue;
            }
            final boolean rename = status.startsWith("R");
            if (at + (rename ? 1 : 0) >= tokens.length) {
                break;   // cut short
            }
            final String before = rename ? tokens[at++] : null;
            final String path = tokens[at++];
            final String now = renamed.getOrDefault(path, path);
            commits.merge(now, 1, Integer::sum);
            if (before != null) {
                // Newer commits of the old path, unless they made a new file there, are of a branch that did not have
                // the rename yet and was merged after it
                final Integer elsewhere = added.contains(before) || before.equals(now) ? null : commits.remove(before);
                if (elsewhere != null) {
                    commits.merge(now, elsewhere, Integer::sum);
                }
                renamed.put(before, now);
            } else if (status.startsWith("A")) {
                added.add(path);
            }
        }
        return commits;
    }

    /// The current commit, null in a repository without commits.
    ///
    /// @throws ChangedFilesException if Git failed
    static @Nullable String head(@NotNull Project project, @NotNull VirtualFile root) {
        return GitChangedFiles.resolve(project, root, "HEAD");
    }

    // What a partial clone left out, `blob:none` or `tree:0`, for each remote; empty for a clone with everything
    private static List<String> partialCloneFilters(Project project, VirtualFile root) {
        final GitCommandResult result = GitChangedFiles.run(project, root, GitCommand.CONFIG,
                "--get-regexp", "^remote\\..*\\.partialclonefilter$");
        // Exit code 1 when nothing has that name
        return !result.success() ? List.of() : result.getOutput().stream()
                .map(line -> line.substring(line.lastIndexOf(' ') + 1)).toList();
    }
}
