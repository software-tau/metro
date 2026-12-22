package stau.metro.testutil;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.ExtensionTestUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.frequency.CommitCountProvider;
import stau.metro.frequency.CommitCounts;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// A [CommitCountProvider] whose counts the test sets, for the tests of what uses a provider with no repository.
public final class FakeCommitCountProvider implements CommitCountProvider {

    /// By name of the file; the files that are not in it have no count.
    public volatile Map<String, Integer> commits;
    public volatile List<String> problems = List.of();
    public volatile boolean available = true;
    /// Runs when the commits are asked, in the thread that counts, before they are given.
    public volatile Runnable whenAsked = null;
    /// The days the commits were counted from, in order.
    public final List<LocalDate> asked = Collections.synchronizedList(new ArrayList<>());

    public FakeCommitCountProvider(Map<String, Integer> commits) {
        this.commits = commits;
    }

    /// Makes this provider the only one, until the disposable is disposed.
    public FakeCommitCountProvider install(Disposable disposable) {
        ExtensionTestUtil.maskExtensions(CommitCountProvider.EP_NAME, List.of(this), disposable);
        return this;
    }

    /// Makes the plugin run as without the Git plugin: no provider at all.
    public static void installNone(Disposable disposable) {
        ExtensionTestUtil.maskExtensions(CommitCountProvider.EP_NAME, List.<CommitCountProvider>of(), disposable);
    }

    @Override
    public boolean isAvailable(@NotNull Project project) {
        return available;
    }

    @Override
    public @NotNull CommitCounts count(@NotNull Project project, @NotNull Collection<VirtualFile> files,
                                       @NotNull LocalDate since) {
        asked.add(since);
        final Map<String, Integer> given = commits;
        if (whenAsked != null) {
            whenAsked.run();
        }
        final Map<VirtualFile, Integer> counts = new HashMap<>();
        for (VirtualFile file : files) {
            if (given.containsKey(file.getName())) {
                counts.put(file, given.get(file.getName()));
            }
        }
        return new CommitCounts(counts, problems);
    }
}
