package stau.metro.testutil;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.ExtensionTestUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.scope.ChangedFilesException;
import stau.metro.scope.ChangedFilesProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/// A [ChangedFilesProvider] whose files the test sets, for the tests of what uses a provider with no repository.
public final class FakeChangedFilesProvider implements ChangedFilesProvider {

    public volatile List<VirtualFile> files;
    public volatile List<String> references = List.of("main", "develop");
    public volatile boolean available = true;
    public volatile Supplier<ChangedFilesException> failure = null;
    /// Runs when the files are asked, in the thread of the run, before they are given or the failure thrown.
    public volatile Runnable whenAsked = null;
    /// The references the scope asked the files of, in order.
    public final List<String> asked = new ArrayList<>();

    public FakeChangedFilesProvider(List<VirtualFile> files) {
        this.files = files;
    }

    /// Makes this provider the only one, until the disposable is disposed.
    public FakeChangedFilesProvider install(Disposable disposable) {
        ExtensionTestUtil.maskExtensions(ChangedFilesProvider.EP_NAME, List.of(this), disposable);
        return this;
    }

    /// Makes the plugin run as without the Git plugin: no provider at all.
    public static void installNone(Disposable disposable) {
        ExtensionTestUtil.maskExtensions(ChangedFilesProvider.EP_NAME, List.<ChangedFilesProvider>of(), disposable);
    }

    @Override
    public boolean isAvailable(@NotNull Project project) {
        return available;
    }

    @Override
    public @NotNull List<String> suggestedReferences(@NotNull Project project) {
        return references;
    }

    @Override
    public @NotNull List<VirtualFile> changedFiles(@NotNull Project project, @NotNull String reference) {
        synchronized (asked) {
            asked.add(reference);
        }
        if (whenAsked != null) {
            whenAsked.run();
        }
        if (failure != null) {
            throw failure.get();
        }
        return files;
    }
}
