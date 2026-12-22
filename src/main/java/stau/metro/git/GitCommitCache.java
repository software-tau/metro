package stau.metro.git;

import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.TestOnly;

import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/// The commits by path of each repository of the project, as counted last: they are the same while the current commit
/// and the period are, so that a refresh of the Summary does not read the history again.
@Service(Service.Level.PROJECT)
public final class GitCommitCache {

    // What the counts of a repository depend on
    private record Key(@NotNull String head, @NotNull LocalDate since, @NotNull Set<String> extensions) {
    }

    private record Counted(@NotNull Key key, @NotNull Map<String, Integer> commits) {
    }

    private final Map<VirtualFile, Counted> counted = new ConcurrentHashMap<>();
    private final AtomicInteger logsRead = new AtomicInteger();

    static @NotNull GitCommitCache getInstance(@NotNull Project project) {
        return project.getService(GitCommitCache.class);
    }

    /// As [GitCommitLog#commitsByPath], for the current commit. A failure is not kept: the next call tries again.
    ///
    /// @return empty for a repository without commits
    @NotNull Map<String, Integer> commitsByPath(@NotNull Project project, @NotNull VirtualFile root,
                                                @NotNull LocalDate since, @NotNull Set<String> extensions) {
        final String head = GitCommitLog.head(project, root);
        if (head == null) {
            return Map.of();
        }
        final Key key = new Key(head, since, Set.copyOf(extensions));
        final Counted known = counted.get(root);
        if (known != null && known.key().equals(key)) {
            return known.commits();
        }
        final Map<String, Integer> commits = GitCommitLog.commitsByPath(project, root, head, since, extensions);
        counted.put(root, new Counted(key, commits));
        logsRead.incrementAndGet();
        return commits;
    }

    @TestOnly
    int logsRead() {
        return logsRead.get();
    }
}
