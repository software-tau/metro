package stau.metro.git;

import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import git4idea.GitBranch;
import git4idea.branch.GitBranchesCollection;
import git4idea.commands.GitCommand;
import git4idea.commands.GitCommandResult;
import git4idea.repo.GitRepository;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/// Where the current branch of each repository left the main one: the last commit that they have in common. With several
/// that could be the main one ([GitReferences#MAIN_LINE]), as `main` and `origin/main`, or `develop`, it is the one
/// whose commit in common is the nearest: the branch started there. Kept while the branches are where they were.
@Service(Service.Level.PROJECT)
public final class GitBranchPoint {

    /// The commit where a branch left another.
    record Point(@NotNull @NonNls String branch, @NotNull @NonNls String commit) {
    }

    // The current commit, and those of the main branches by their names
    private record Tips(@NotNull String head, @NotNull Map<String, String> mainLine) {
    }

    private record Known(@NotNull Tips tips, @Nullable Point point) {
    }

    /// A file in a commit.
    ///
    /// @param path what it was called there
    /// @param blob the name that Git gives to its content
    record Place(@NotNull @NonNls String path, @NotNull @NonNls String blob) {
    }

    // Where a file was looked for in a commit
    private record Search(@NotNull String commit, @NotNull VirtualFile root, @NotNull String path) {
    }

    // What the files that are called in another way now were called in a commit, by what they are called now
    private record Renames(int round, @NotNull String commit, @NotNull Map<String, String> before) {
    }

    private final Project project;
    private final Map<VirtualFile, Known> known = new ConcurrentHashMap<>();
    private final Map<Search, Optional<Place>> places = new ConcurrentHashMap<>();
    // by the root
    private final Map<VirtualFile, Renames> renames = new ConcurrentHashMap<>();
    // counts the times that the files of the project may have changed their names
    private final AtomicInteger round = new AtomicInteger();

    GitBranchPoint(@NotNull Project project) {
        this.project = project;
    }

    static @NotNull GitBranchPoint getInstance(@NotNull Project project) {
        return project.getService(GitBranchPoint.class);
    }

    /// It runs Git, so not in the EDT nor inside a read action.
    ///
    /// @return `null` on a main branch, in a repository without one or without commits, and when the histories have
    ///         nothing in common, as in a shallow clone
    @Nullable Point of(@NotNull GitRepository repository) {
        final Tips tips = tipsOf(repository);
        if (tips == null) {
            return null;
        }
        final VirtualFile root = repository.getRoot();
        final Known last = known.get(root);
        if (last != null && last.tips().equals(tips)) {
            return last.point();
        }
        final Point point = nearest(root, tips);
        known.put(root, new Known(tips, point));
        if (last == null || point == null || !point.equals(last.point())) {
            places.keySet().removeIf(search -> search.root().equals(root));
        }
        return point;
    }

    /// The file with a path in the commit of a point. It is kept, also that there is none, as a commit does not change.
    ///
    /// @param look looks for it, and returns `null` if there is none
    @Nullable Place placeOf(@NotNull VirtualFile root, @NotNull Point point, @NotNull String path,
                            @NotNull Supplier<@Nullable Place> look) {
        final Search search = new Search(point.commit(), root, path);
        final Optional<Place> known = places.get(search);
        if (known != null) {
            return known.orElse(null);
        }
        final Place found = look.get();
        places.put(search, Optional.ofNullable(found));
        return found;
    }

    /// What a file was called in the commit of a point, or `null` if Git takes it for none of those that were there.
    /// Git compares the whole tree to tell it, so it is asked once for all the files of the repository, until
    /// [#filesChanged].
    ///
    /// @param path what it is called now
    /// @param look asks for those of the repository, by what they are called now
    @Nullable String nameBefore(@NotNull VirtualFile root, @NotNull Point point, @NotNull String path,
                                @NotNull Supplier<@NotNull Map<String, String>> look) {
        // before asking: an answer of while the files change is not one of after
        final int now = round.get();
        Renames known = renames.get(root);
        if (known == null || known.round() != now || !known.commit().equals(point.commit())) {
            known = new Renames(now, point.commit(), look.get());
            renames.put(root, known);
        }
        return known.before().get(path);
    }

    /// The files of the project may have other names now, or Git may know of others. From any thread.
    void filesChanged() {
        round.incrementAndGet();
    }

    private static @Nullable Tips tipsOf(GitRepository repository) {
        final String head = repository.getCurrentRevision();
        final GitBranch current = repository.getCurrentBranch();
        if (head == null || current != null && GitReferences.MAIN_LINE.contains(current.getName())) {
            return null;
        }
        final GitBranchesCollection branches = repository.getBranches();
        final Map<String, String> byName = new LinkedHashMap<>();
        branches.getLocalBranches().forEach(each -> put(byName, each, branches));
        branches.getRemoteBranches().forEach(each -> put(byName, each, branches));
        return byName.isEmpty() ? null : new Tips(head, byName);
    }

    private static void put(Map<String, String> byName, GitBranch branch, GitBranchesCollection branches) {
        final var tip = branches.getHash(branch);
        if (tip != null && GitReferences.MAIN_LINE.contains(branch.getName())) {
            byName.put(branch.getName(), tip.asString());
        }
    }

    private @Nullable Point nearest(VirtualFile root, Tips tips) {
        // the best commit in common of the current one with a merge of all the others is the nearest of all
        final List<String> commits = new ArrayList<>(List.of("HEAD"));
        commits.addAll(tips.mainLine().values());
        final GitCommandResult result =
                GitChangedFiles.run(project, root, GitCommand.MERGE_BASE, commits.toArray(String[]::new));
        final String commit = result.success() ? result.getOutputAsJoinedString().trim() : "";
        if (commit.isEmpty()) {
            return null;
        }
        return GitReferences.MAIN_LINE.stream()
                .filter(name -> tips.mainLine().containsKey(name) && GitChangedFiles.run(project, root,
                        GitCommand.MERGE_BASE, "--is-ancestor", commit, tips.mainLine().get(name)).success())
                .findFirst().map(name -> new Point(name, commit)).orElse(null);
    }
}
