package stau.metro.git;

import com.intellij.openapi.fileEditor.impl.LoadTextUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vcs.VcsException;
import com.intellij.openapi.vcs.changes.ChangeListManager;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import git4idea.commands.GitCommand;
import git4idea.commands.GitCommandResult;
import git4idea.repo.GitRepository;
import git4idea.repo.GitRepositoryManager;
import git4idea.util.GitFileUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.changes.UnreadableChangeException;
import stau.metro.newcode.BaseVersion;
import stau.metro.newcode.BaseVersionProvider;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The version that a file had where the current branch left the main one ([GitBranchPoint]): what is new is what the
/// branch adds, committed or not. On the main branch itself, or where there is none, it has no answer, and what is new
/// is what is not committed.
public final class GitBaseVersions implements BaseVersionProvider {

    /// A file as it was in a commit.
    ///
    /// @param place where the file was in the commit of the point, or `null` if it was not there
    private record InCommit(@NotNull Project project, @NotNull VirtualFile root, @NotNull VirtualFile file,
                            @NotNull GitBranchPoint.Point point, @Nullable GitBranchPoint.Place place)
            implements BaseVersion {

        @Override
        public @NotNull String branch() {
            return point.branch();
        }

        // two commits may have the same content of the file
        @Override
        public @NotNull Object id() {
            return List.of(point.branch(), place == null ? "" : place.blob());
        }

        @Override
        public @Nullable String text() {
            if (place == null) {
                return null;
            }
            try {
                final byte[] content = GitFileUtils.getFileContent(project, root, point.commit(), place.path());
                // with the encoding of the file, without telling it anything of this content
                return LoadTextUtil.getTextByBinaryPresentation(content, file, false, false).toString();
            } catch (VcsException e) {
                throw new UnreadableChangeException(file.getName(), e);
            }
        }
    }

    @Override
    public @Nullable BaseVersion baseOf(@NotNull Project project, @NotNull VirtualFile file) {
        final GitRepository repository = GitRepositoryManager.getInstance(project).getRepositoryForFile(file);
        final String path = repository == null ? null : VfsUtilCore.getRelativePath(file, repository.getRoot());
        final ChangeListManager lists = ChangeListManager.getInstance(project);
        if (path == null || lists.isIgnoredFile(file)) {
            return null;
        }
        final GitBranchPoint points = GitBranchPoint.getInstance(project);
        final GitBranchPoint.Point point = points.of(repository);
        if (point == null) {
            return null;
        }
        final VirtualFile root = repository.getRoot();
        final GitBranchPoint.Place same =
                points.placeOf(root, point, path, () -> placeAt(project, root, point, path, file));
        // Git does not take for renamed what it does not know
        final String before = same != null || lists.isUnversioned(file) ? null
                : points.nameBefore(root, point, path, () -> renamesSince(project, root, point, file));
        final GitBranchPoint.Place place = before == null ? same
                : points.placeOf(root, point, before, () -> placeAt(project, root, point, before, file));
        return new InCommit(project, root, file, point, place);
    }

    @Override
    public void versionsChanged(@NotNull Project project) {
        final GitBranchPoint points = project.getServiceIfCreated(GitBranchPoint.class);
        if (points != null) {
            points.filesChanged();
        }
    }

    // The content with that path in the commit, which comes as "100644 blob <name>\t<path>"; null if there is none
    private static @Nullable GitBranchPoint.Place placeAt(Project project, VirtualFile root, GitBranchPoint.Point point,
                                                          String path, VirtualFile file) {
        final String entry = outputOf(project, root, file, GitCommand.LS_TREE, "-z", point.commit(), "--", path);
        return entry.isEmpty() ? null : new GitBranchPoint.Place(path, entry.substring(0, entry.indexOf('\t')));
    }

    // What each file that Git takes for renamed was called in the commit, by what it is called now. It comes as
    // "R090\0<before>\0<now>\0" for each
    private static Map<String, String> renamesSince(Project project, VirtualFile root, GitBranchPoint.Point point,
                                                    VirtualFile file) {
        final String[] renames = outputOf(project, root, file, GitCommand.DIFF,
                "--name-status", "-z", "--find-renames", "--diff-filter=R", point.commit(), "--").split("\0");
        final Map<String, String> before = new HashMap<>();
        for (int i = 0; i + 2 < renames.length; i += 3) {
            before.put(renames[i + 2], renames[i + 1]);
        }
        return before;
    }

    private static String outputOf(Project project, VirtualFile root, VirtualFile file, GitCommand command,
                                   String... parameters) {
        final GitCommandResult result = GitChangedFiles.run(project, root, command, parameters);
        if (!result.success()) {
            throw new UnreadableChangeException(file.getName(), GitChangedFiles.failed(root, result));
        }
        // the names of the files have no end of line that matters here, and with -z the entries end in a NUL
        return String.join("\n", result.getOutput());
    }
}
