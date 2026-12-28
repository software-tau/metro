package stau.metro.git;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.frequency.CommitCountProvider;
import stau.metro.frequency.CommitCounts;
import stau.metro.scope.ChangedFilesException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Counts the commits that changed the files of the Git repositories of the project. Registered by the optional
/// descriptor that depends on the Git plugin.
public final class GitCommitCountProvider implements CommitCountProvider {

    private static final Logger LOG = Logger.getInstance(GitCommitCountProvider.class);

    // Counted always, so that a file keeps the commits of when it was Java, and the counts serve whatever is asked
    private static final Set<String> EXTENSIONS = Set.of("java", "kt", "kts");

    @Override
    public boolean isAvailable(@NotNull Project project) {
        return !GitChangedFilesProvider.roots(project).isEmpty();
    }

    @Override
    public @NotNull CommitCounts count(@NotNull Project project, @NotNull Collection<VirtualFile> files,
                                       @NotNull LocalDate since) {
        return count(project, GitChangedFilesProvider.roots(project), files, since);
    }

    /// The commits that changed the files in the repositories at `roots`.
    static @NotNull CommitCounts count(@NotNull Project project, @NotNull List<VirtualFile> roots,
                                       @NotNull Collection<VirtualFile> files, @NotNull LocalDate since) {
        final Map<VirtualFile, VirtualFile> known = rootsByDirectory(roots);
        final Set<String> extensions = new HashSet<>(EXTENSIONS);
        // the files of each root, with the directory that each one is under
        final Map<VirtualFile, Map<VirtualFile, VirtualFile>> byRoot = new LinkedHashMap<>();
        for (VirtualFile file : files) {
            final VirtualFile directory = rootOf(file, known.keySet());
            if (directory != null) {
                byRoot.computeIfAbsent(known.get(directory), key -> new LinkedHashMap<>()).put(file, directory);
                if (file.getExtension() != null) {
                    extensions.add(file.getExtension());
                }
            }
        }
        final Map<VirtualFile, Integer> commits = new HashMap<>();
        final List<String> problems = new ArrayList<>();
        byRoot.forEach((root, ofRoot) -> {
            ProgressManager.checkCanceled();
            final Map<String, Integer> byPath;
            try {
                byPath = GitCommitCache.getInstance(project).commitsByPath(project, root, since, extensions);
            } catch (ChangedFilesException e) {
                // A command killed because the count was cancelled fails too
                ProgressManager.checkCanceled();
                LOG.info("The commits of the files in a repository were not counted: " + e.getMessage());
                problems.add(e.getMessage());
                return;
            }
            ofRoot.forEach((file, directory) ->
                    commits.put(file, byPath.getOrDefault(VfsUtilCore.getRelativePath(file, directory, '/'), 0)));
        });
        return new CommitCounts(commits, problems);
    }

    // The roots by the directories that their files can be under: themselves and, as build tools give the content of
    // the project by its real path, their own without symbolic links
    private static Map<VirtualFile, VirtualFile> rootsByDirectory(List<VirtualFile> roots) {
        final Map<VirtualFile, VirtualFile> byDirectory = new HashMap<>();
        roots.forEach(root -> byDirectory.put(root, root));
        for (VirtualFile root : roots) {
            final VirtualFile real = root.getCanonicalFile();
            if (real != null) {
                byDirectory.putIfAbsent(real, root);
            }
        }
        return byDirectory;
    }

    // The innermost repository that holds the file: a submodule, or a repository inside another
    private static @Nullable VirtualFile rootOf(VirtualFile file, Set<VirtualFile> roots) {
        for (VirtualFile folder = file.getParent(); folder != null; folder = folder.getParent()) {
            if (roots.contains(folder)) {
                return folder;
            }
        }
        return null;
    }
}
