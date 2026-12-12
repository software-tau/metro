package stau.metro.testutil;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.settings.RunSettings;

/// The measurement settings that a project of a test shares, as `.idea/stau-metro-run.xml` would: the project of a
/// light test outlives the test, so they are taken back when the test ends.
public final class SharedRunSettings {

    private SharedRunSettings() {
    }

    /// Makes the project share the settings until the disposable is disposed (the test's `getTestRootDisposable()`),
    /// when it shares what it shared before.
    ///
    /// @param settings the settings to share; `null` to share none
    public static void share(@NotNull Project project, @Nullable RunSettings settings, @NotNull Disposable until) {
        final ProjectRunSettings store = ProjectRunSettings.getInstance(project);
        final RunSettings saved = store.getShared();
        store.setShared(settings);
        Disposer.register(until, () -> store.setShared(saved));
    }
}
