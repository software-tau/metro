package stau.metro.action;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.wm.ToolWindowManager;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunListener;
import stau.metro.run.MetricsRunner;
import stau.metro.run.RunHistory;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.ui.results.MetricsView;

/// Starts a calculation and opens its results in the tool window, or says why there is nothing to show. What
/// Calculate Metrics does once the user has chosen, and what Repeat Last Calculation does with what was chosen.
final class MetricsLauncher {

    private MetricsLauncher() {
    }

    /// Remembers the scope and the profile as the last calculation, and calculates in the background.
    static void launch(@NotNull Project project, @NotNull AnalysisScope scope, @NotNull MetricsProfile profile,
                       boolean onlyWarnings) {
        LastCalculation.getInstance(project).remember(scope, profile);
        final MetricsRun run = new MetricsRun();
        new MetricsRunner(project, scope) {

            @Override
            public void onFinish() {
                run.setOrigin(profile, scope);
                // getScope(): for a scope of changed files, the one with the files listed for this run
                if (!run.hasResults() || isWithoutFiles(getScope())) {
                    // a run without values opens no tab, has nothing to compare and stays out of the history,
                    // where it would push out a run with values
                    tell(project, noResultsMessage(run, profile, getScope()));
                    return;
                }
                RunHistory.getInstance(project).saveInBackground(run);
                if (onlyWarnings && !run.hasWarnings(profile)) {
                    tell(project, MetroBundle.message("ui.run.nothing-exceeds"));
                } else {
                    new MetricsView(project).show(run, profile, scope, onlyWarnings);
                }
                // last, once the run is shown and on its way to the history
                MetricsRunListener.publish(project, run, profile);
            }
        }.execute(profile, run);
    }

    // A scope of changed files that listed none: the project measures as zero files, which is not worth a tab
    private static boolean isWithoutFiles(AnalysisScope scope) {
        return scope instanceof ChangedFilesScope changed && changed.getFiles().isEmpty();
    }

    /// Why a run has no values to show: the profile blames itself only when no metric was calculated at all, and a
    /// scope of changed files that listed none, or none to measure (only a `README.md`, say), says that nothing has
    /// changed.
    @NotNull
    static String noResultsMessage(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                                   @NotNull AnalysisScope scope) {
        final var calculated = run.getCalculatedMetrics();
        if (calculated != null && calculated.isEmpty()) {
            return MetroBundle.message("profile.has.no.enabled.metrics", profile.getName());
        }
        return scope instanceof ChangedFilesScope changed && (isWithoutFiles(changed) || run.getSourceFiles() == 0)
                ? MetroBundle.message("scope.changed-files.nothing", changed.getReference())
                : MetroBundle.message("profile.metrics.got.no.values", profile.getName());
    }

    /// The profile as it is now: a prebuilt one is the same object, a user one may have been reloaded; `null` if it
    /// was deleted.
    static @Nullable MetricsProfile currentVersionOf(@NotNull MetricsProfile profile) {
        return MetricsProfileRepository.getInstance().currentVersionOf(profile);
    }

    static void tell(@NotNull Project project, @Nls String message) {
        if (!project.isDisposed()) {
            ToolWindowManager.getInstance(project).notifyByBalloon(MetricsView.TOOL_WINDOW_ID, MessageType.INFO, message);
        }
    }
}
