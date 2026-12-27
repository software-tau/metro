package stau.metro.action;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunListener;
import stau.metro.run.MetricsRunner;
import stau.metro.run.RunHistory;
import stau.metro.ui.results.MetricsView;
import stau.metro.ui.results.NoResults;

import java.util.function.Consumer;

/// Starts a calculation and opens its results in the tool window, or says why there is nothing to show. What
/// Calculate Metrics does once the user has chosen, and what Repeat Last Calculation does with what was chosen.
public final class MetricsLauncher {

    private MetricsLauncher() {
    }

    /// Remembers the scope and the profile as the last calculation, and calculates in the background.
    public static void launch(@NotNull Project project, @NotNull AnalysisScope scope, @NotNull MetricsProfile profile,
                              boolean onlyWarnings) {
        launch(project, scope, profile, onlyWarnings, run -> {
        });
    }

    /// As [#launch(Project, AnalysisScope, MetricsProfile, boolean)], and does something more with the run.
    ///
    /// @param then given the run in the EDT, once it is final and shown; not if it ends without results
    static void launch(@NotNull Project project, @NotNull AnalysisScope scope, @NotNull MetricsProfile profile,
                       boolean onlyWarnings, @NotNull Consumer<@NotNull MetricsRun> then) {
        LastCalculation.getInstance(project).remember(scope, profile);
        final MetricsRun run = new MetricsRun();
        new MetricsRunner(project, scope) {

            @Override
            public void onFinish() {
                run.setOrigin(profile, scope);
                // a run of part of the project does not know that an element shares its name with one out of it
                run.alignKeys(null, ProjectBaseline.acceptancesOf(project));
                // getScope(): for a scope of changed files, the one with the files listed for this run
                final String noResults = NoResults.reason(run, profile, getScope());
                if (noResults != null) {
                    tell(project, noResults);
                    return;
                }
                RunHistory.getInstance(project).saveInBackground(run);
                if (onlyWarnings && !run.hasWarnings(profile)) {
                    tell(project, nothingBeyondAThreshold());
                } else {
                    new MetricsView(project).show(run, profile, scope, onlyWarnings);
                }
                // last, once the run is shown and on its way to the history
                MetricsRunListener.publish(project, run, profile);
                then.accept(run);
            }
        }.execute(profile, run);
    }

    /// The profile as it is now: a prebuilt one is the same object, a user one may have been reloaded; `null` if it
    /// was deleted.
    static @Nullable MetricsProfile currentVersionOf(@NotNull MetricsProfile profile) {
        return MetricsProfileRepository.getInstance().currentVersionOf(profile);
    }

    // What hides the values is a box of the dialog, named as the dialog shows it
    static @NotNull @Nls String nothingBeyondAThreshold() {
        return MetroBundle.message("ui.run.nothing-exceeds",
                UIUtil.removeMnemonic(MetroBundle.message("ui.scope.only-exceeding")));
    }

    static void tell(@NotNull Project project, @Nls String message) {
        if (!project.isDisposed()) {
            ToolWindowManager.getInstance(project).notifyByBalloon(MetricsView.TOOL_WINDOW_ID, MessageType.INFO, message);
        }
    }
}
