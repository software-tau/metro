package stau.metro.testutil;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.settings.ExcludedCode;
import stau.metro.settings.ProjectRunSettings;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/// The code that a project of a test excludes from the metrics, as `.idea/stau-metro-run.xml` would: the project of a
/// light test outlives the test, so it is taken back when the test ends.
public final class ExcludedPaths {

    private ExcludedPaths() {
    }

    /// Makes the project exclude the patterns, and no others, until the disposable is disposed (the test's
    /// `getTestRootDisposable()`), when it excludes what it excluded before.
    public static void set(@NotNull Project project, @NotNull Disposable until, @NotNull String... patterns) {
        final ProjectRunSettings store = ProjectRunSettings.getInstance(project);
        final ExcludedCode saved = store.getExcluded();
        store.setExcluded(ExcludedCode.of(List.of(patterns)));
        Disposer.register(until, () -> store.setExcluded(saved));
    }

    /// The same for files and directories, by their paths: those of the project of a light test are out of its
    /// directory.
    public static void set(@NotNull Project project, @NotNull Disposable until, @NotNull VirtualFile... files) {
        set(project, until, Arrays.stream(files)
                .map(file -> Objects.requireNonNull(ExcludedCode.entryFor(project, file))).toArray(String[]::new));
    }
}
