package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.wm.ToolWindowManager;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunListener;
import stau.metro.run.MetricsRunner;
import stau.metro.run.RunHistory;
import stau.metro.run.RunningScopes;

import javax.swing.*;
import java.util.function.Supplier;

/**
 * Calculates the scope and the profile of the view again and shows the new run. A run with nothing to show
 * ({@link NoResults}) leaves the results of the view as they are and only says why. Not dumb-aware: the run needs the
 * indexes. The description of the disabled action says why.
 */
abstract class RecalculateAction extends AnAction implements TooltipDescriptionProvider {

    protected final MetricsView view;
    private final Project project;
    private final Supplier<String> description;

    RecalculateAction(@NotNull MetricsView view, @NotNull Project project, @NotNull Supplier<String> text,
                      @NotNull Supplier<String> description, @NotNull Icon icon) {
        super(text, description, icon);
        this.view = view;
        this.project = project;
        this.description = description;
    }

    /**
     * Shows the new run in the view, from the callback of the runner that calculated it.
     */
    protected abstract void show(@NotNull MetricsRun run);

    // One run at a time per view: a second one would compare the run with itself. Nor while a run of its scope lasts
    // elsewhere: the scope is the object of the calculation that opened the view, which Repeat Last Calculation and
    // the other views of that calculation share, and two runs must not work on it at once
    @Override
    public void update(@NotNull AnActionEvent event) {
        final AnalysisScope scope = view.getCurrentScope();
        final boolean running = view.isCalculating()
                || scope != null && RunningScopes.getInstance(project).isRunning(scope);
        event.getPresentation().setEnabled(!running);
        // the platform disables it while the IDE indexes
        event.getPresentation().setDescription(running ? MetroBundle.message("scope.already.running")
                : DumbService.isDumb(project) ? MetroBundle.message("ui.rerun.indexing") : description.get());
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final AnalysisScope scope = view.getCurrentScope();
        final MetricsProfile profile = view.getCurrentProfile();
        final MetricsRun metricsRun = new MetricsRun();
        // The files that changed since a reference are found on disk, as Repeat Last Calculation finds them
        FileDocumentManager.getInstance().saveAllDocuments();
        view.setCalculating(true);
        new MetricsRunner(project, scope) {

            @Override
            public void onEnd() {
                view.setCalculating(false);
            }

            @Override
            public void onFinish() {
                metricsRun.setOrigin(profile, scope);
                // as Calculate Metrics does: the elements get the keys that the acceptances of the project have
                metricsRun.alignKeys(null, ProjectBaseline.acceptancesOf(project));
                // getScope(): for a scope of changed files, the one with the files listed for this run
                final String noResults = NoResults.reason(metricsRun, profile, getScope());
                if (noResults != null) {
                    if (view.isOpen()) {
                        ToolWindowManager.getInstance(project).notifyByBalloon(MetricsView.TOOL_WINDOW_ID,
                                MessageType.INFO, noResults);
                    }
                    return;
                }
                RunHistory.getInstance(project).saveInBackground(metricsRun);
                // The run is kept in the history all the same; a tab closed meanwhile shows nothing
                if (view.isOpen()) {
                    show(metricsRun);
                }
                // last, as Calculate Metrics does
                MetricsRunListener.publish(project, metricsRun, profile);
            }
        }.execute(profile, metricsRun);
    }
}
