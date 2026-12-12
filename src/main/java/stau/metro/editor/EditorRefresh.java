package stau.metro.editor;

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.ProfileChangeListener;
import stau.metro.profile.ProfileSelectionListener;

import java.util.function.Predicate;

/// Highlights the open files again when what the hints and the inspection show changes without an edit: a profile is
/// saved or reloaded, another one is selected, or the plugin language changes. Registered in `plugin.xml` as a
/// listener of `MetricsProfileRepository.PROFILE_CHANGED` and `PROFILE_SELECTED`.
public final class EditorRefresh implements ProfileChangeListener, ProfileSelectionListener {

    private static final @NonNls String REASON = "Stau Metro thresholds or language changed";

    @Override
    public void profileChanged(@NotNull String profileName) {
        restartHighlighting();
    }

    @Override
    public void profileSelected(@NotNull MetricsProfile profile) {
        restartHighlighting();
    }

    /// Restarts the highlighting of the open projects; from any thread.
    public static void restartHighlighting() {
        restartHighlighting(project -> true);
    }

    /// Restarts the highlighting of the open projects that the filter accepts; from any thread.
    public static void restartHighlighting(@NotNull Predicate<Project> filter) {
        for (final Project project : ProjectManager.getInstance().getOpenProjects()) {
            if (!project.isDisposed() && filter.test(project)) {
                DaemonCodeAnalyzer.getInstance(project).restart(REASON);
            }
        }
    }
}
