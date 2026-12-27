package stau.metro.git;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import git4idea.commands.Git;
import git4idea.commands.GitCommand;
import git4idea.commands.GitCommandResult;
import git4idea.commands.GitLineHandler;
import git4idea.repo.GitRemote;
import git4idea.repo.GitRepository;
import git4idea.repo.GitRepositoryManager;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.sharing.IgnoreRule;
import stau.metro.sharing.RepositoryProvider;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/// The Git repositories of a project, for what the plugin helps to share. Registered by the optional descriptor that
/// depends on the Git plugin.
///
/// The repository of a file is looked for on the disk and not among those the IDE has registered, which it does in the
/// background once the project is open and only for the roots it knows.
public final class GitRepositoryProvider implements RepositoryProvider {

    @NonNls
    private static final String DOT_GIT = ".git";
    @NonNls
    private static final String NEGATION = "!";
    // git check-ignore: no path is ignored
    private static final int NONE_IGNORED = 1;

    @Override
    public @NotNull List<String> remoteUrls(@NotNull Project project) {
        final List<String> origins = new ArrayList<>();
        final List<String> others = new ArrayList<>();
        if (!project.isDisposed()) {
            for (GitRepository repository : GitRepositoryManager.getInstance(project).getRepositories()) {
                for (GitRemote remote : repository.getRemotes()) {
                    (GitRemote.ORIGIN.equals(remote.getName()) ? origins : others).addAll(remote.getUrls());
                }
            }
        }
        origins.addAll(others);
        return origins;
    }

    /// The nearest directory above the file with a `.git` entry: a directory or, in a linked worktree or a submodule,
    /// a file.
    @Override
    public @Nullable Path repositoryOf(@NotNull Path file) {
        for (Path directory = file; directory != null; directory = directory.getParent()) {
            if (Files.exists(directory.resolve(DOT_GIT))) {
                return directory;
            }
        }
        return null;
    }

    @Override
    public @Nullable IgnoreRule ignoreRuleOf(@NotNull Project project, @NotNull Path file) throws IOException {
        final Path root = repositoryOf(file);
        final VirtualFile directory = root == null ? null
                : LocalFileSystem.getInstance().refreshAndFindFileByNioFile(root);
        if (directory == null) {
            return null;
        }
        final GitCommandResult result = checkIgnore(project, directory,
                root.relativize(file).toString().replace('\\', '/'));
        if (!result.success()) {
            if (result.getExitCode() == NONE_IGNORED && result.getErrorOutput().isEmpty()) {
                return null;
            }
            throw new IOException("git check-ignore: exit code " + result.getExitCode() + ", "
                    + result.getErrorOutputAsJoinedString());
        }
        return ruleOf(root, String.join("\n", result.getOutput()));
    }

    // Without --no-index, Git does not name a rule for a file that is already in the index. With -z it writes the names
    // as they are, and then it reads them from its input. It is given the path in the repository, which is the same
    // whatever links the path of the repository goes through.
    private static GitCommandResult checkIgnore(Project project, VirtualFile root, String path) {
        final GitLineHandler handler = new GitLineHandler(project, root, GitCommand.CHECK_IGNORE);
        handler.setSilent(true);
        handler.addParameters("-v", "-z", "--stdin");
        handler.setInputProcessor(input -> {
            try (input) {
                input.write((path + "\0").getBytes(StandardCharsets.UTF_8));
            }
        });
        return Git.getInstance().runCommand(handler);
    }

    /// The rule in what `git check-ignore -v -z` writes for one path: the source, the line, the pattern and the path,
    /// each ended by a NUL. With `-v` Git also names the negated pattern that keeps a file from being ignored.
    static @Nullable IgnoreRule ruleOf(@NotNull Path root, @NotNull String output) throws IOException {
        final String[] fields = output.split("\0", -1);
        if (fields.length < 4) {
            throw new IOException("git check-ignore wrote: " + output);
        }
        final String pattern = fields[2];
        if (pattern.startsWith(NEGATION)) {
            return null;
        }
        try {
            return new IgnoreRule(root.resolve(fields[0]).normalize(), Integer.parseInt(fields[1]), pattern);
        } catch (IllegalArgumentException e) {   // InvalidPathException and NumberFormatException
            throw new IOException("git check-ignore wrote: " + output, e);
        }
    }
}
