package stau.metro.git;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import git4idea.GitLocalBranch;
import git4idea.GitRemoteBranch;
import git4idea.repo.GitRepository;
import git4idea.repo.GitRepositoryManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.scope.ChangedFilesException;
import stau.metro.scope.ChangedFilesProvider;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/// The files changed since a branch or a commit in the Git repositories of the project. Registered by the optional
/// descriptor that depends on the Git plugin; the only class of the plugin, with its package, that uses it.
public final class GitChangedFilesProvider implements ChangedFilesProvider {

    @Override
    public boolean isAvailable(@NotNull Project project) {
        return !repositories(project).isEmpty();
    }

    @Override
    public @NotNull List<String> suggestedReferences(@NotNull Project project) {
        final List<GitRepository> repositories = repositories(project);
        final Set<String> names = new LinkedHashSet<>();
        for (GitRepository repository : repositories) {
            for (GitLocalBranch branch : repository.getBranches().getLocalBranches()) {
                names.add(branch.getName());
            }
            for (GitRemoteBranch branch : repository.getBranches().getRemoteBranches()) {
                names.add(branch.getNameForLocalOperations());
            }
        }
        return GitReferences.defaultFirst(names, repositories.isEmpty() ? null : repositories.get(0).getCurrentBranchName());
    }

    @Override
    public @NotNull List<VirtualFile> changedFiles(@NotNull Project project, @NotNull String reference) {
        final List<VirtualFile> roots = new ArrayList<>();
        for (GitRepository repository : repositories(project)) {
            roots.add(repository.getRoot());
        }
        return changedFiles(project, roots, reference);
    }

    /// The files changed in the repositories at `roots`. A repository that has no such reference contributes only its
    /// uncommitted changes, as long as another one has it.
    ///
    /// @throws ChangedFilesException if no repository has the reference, a repository that has it shares no history
    ///         with its current commit, or Git failed
    static @NotNull List<VirtualFile> changedFiles(@NotNull Project project, @NotNull List<VirtualFile> roots,
                                                   @NotNull String reference) {
        final Set<VirtualFile> files = new LinkedHashSet<>();
        boolean known = false;
        for (VirtualFile root : roots) {
            final String base = GitChangedFiles.resolve(project, root, reference);
            known |= base != null;
            if (base != null) {
                GitChangedFiles.requireCommonHistory(project, root, reference, base);
            }
            for (String relative : GitChangedFiles.changedPaths(project, root, base)) {
                final VirtualFile file = find(root, relative);
                if (file != null && !file.isDirectory()) {
                    files.add(file);
                }
            }
        }
        if (!known) {
            throw new ChangedFilesException(MetroBundle.message("scope.changed-files.unknown-reference", reference));
        }
        return new ArrayList<>(files);
    }

    // The file may have been created since the file system was last refreshed
    private static @Nullable VirtualFile find(VirtualFile root, String relative) {
        try {
            return LocalFileSystem.getInstance().refreshAndFindFileByNioFile(Path.of(root.getPath()).resolve(relative));
        } catch (InvalidPathException e) {
            return null;
        }
    }

    private static List<GitRepository> repositories(Project project) {
        return project.isDisposed() ? List.of() : GitRepositoryManager.getInstance(project).getRepositories();
    }
}
