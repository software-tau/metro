package stau.metro.git;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import git4idea.GitLocalBranch;
import git4idea.GitRemoteBranch;
import git4idea.repo.GitRepository;
import git4idea.repo.GitRepositoryManager;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.scope.ChangedFilesException;
import stau.metro.scope.ChangedFilesProvider;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/// The files changed since a branch or a commit in the Git repositories of the project. Registered by the optional
/// descriptor that depends on the Git plugin; its package is the only one of the plugin that uses it.
public final class GitChangedFilesProvider implements ChangedFilesProvider {

    @NonNls
    private static final String DOT_GIT = ".git";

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
        return changedFiles(project, roots(project), reference);
    }

    @Override
    public boolean isAvailable(@NotNull Project project, @NotNull VirtualFile directory) {
        return isAvailable(project) || rootOf(directory) != null;
    }

    /// The files changed in the repositories of the project and in the one that holds `directory`, which the IDE may
    /// not have registered: it does so in the background once the project is open, and only from `.idea/vcs.xml` or
    /// its detection of the roots of the project.
    @Override
    public @NotNull List<VirtualFile> changedFiles(@NotNull Project project, @NotNull String reference,
                                                   @NotNull VirtualFile directory) {
        final List<VirtualFile> roots = roots(project);
        final VirtualFile root = rootOf(directory);
        if (root != null && !roots.contains(root)) {
            roots.add(root);
        }
        return changedFiles(project, roots, reference);
    }

    /// The files changed in the repositories at `roots`. A repository that has no such reference contributes only its
    /// uncommitted changes, as long as another one has it.
    ///
    /// @throws ChangedFilesException if no repository has the reference (with the reason
    ///         [ChangedFilesException.Reason#SHALLOW_CLONE] when one of them is a shallow clone, which may lack it), a
    ///         repository that has it shares no history with its current commit, or Git failed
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
                final VirtualFile file = find(project, root, relative);
                if (file != null && !file.isDirectory()) {
                    files.add(file);
                }
            }
        }
        if (!known) {
            // A shallow clone, as CI services check out by default, may lack a branch that the full repository has
            for (VirtualFile root : roots) {
                if (GitChangedFiles.isShallow(project, root)) {
                    throw new ChangedFilesException(ChangedFilesException.Reason.SHALLOW_CLONE, MetroBundle.message(
                            "scope.changed-files.unknown-reference.shallow", reference, root.getPath()));
                }
            }
            throw new ChangedFilesException(MetroBundle.message("scope.changed-files.unknown-reference", reference));
        }
        return new ArrayList<>(files);
    }

    // Build tools give the modules by their real path, and the repository may have a symbolic link in its own, as the
    // project was opened by it: the file is then the one that a module has
    private static @Nullable VirtualFile find(Project project, VirtualFile root, String relative) {
        final VirtualFile file = find(root, relative);
        final VirtualFile realRoot = root.getCanonicalFile();
        if (file == null || realRoot == null || realRoot.equals(root) || isInModule(project, file)) {
            return file;
        }
        final VirtualFile real = find(realRoot, relative);
        return real != null && isInModule(project, real) ? real : file;
    }

    // Not whether it is in the content of the project, as everything under the directory that it was opened by is
    private static boolean isInModule(Project project, VirtualFile file) {
        return ReadAction.computeBlocking(() -> ProjectFileIndex.getInstance(project).getModuleForFile(file) != null);
    }

    // The file may have been created since the file system was last refreshed
    private static @Nullable VirtualFile find(VirtualFile root, String relative) {
        try {
            return LocalFileSystem.getInstance().refreshAndFindFileByNioFile(Path.of(root.getPath()).resolve(relative));
        } catch (InvalidPathException e) {
            return null;
        }
    }

    /// The roots of the repositories the project has registered. Cheap, and safe to call in the EDT.
    static List<VirtualFile> roots(Project project) {
        final List<VirtualFile> roots = new ArrayList<>();
        for (GitRepository repository : repositories(project)) {
            roots.add(repository.getRoot());
        }
        return roots;
    }

    // The root of the working tree the directory is in: the directory itself or the nearest one above it with a .git
    // entry, a directory or, in a linked worktree or a submodule, a file
    private static @Nullable VirtualFile rootOf(VirtualFile directory) {
        if (!directory.isInLocalFileSystem()) {
            return null;
        }
        for (Path path = directory.toNioPath(); path != null; path = path.getParent()) {
            if (Files.exists(path.resolve(DOT_GIT))) {
                return LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path);
            }
        }
        return null;
    }

    private static List<GitRepository> repositories(Project project) {
        return project.isDisposed() ? List.of() : GitRepositoryManager.getInstance(project).getRepositories();
    }
}
