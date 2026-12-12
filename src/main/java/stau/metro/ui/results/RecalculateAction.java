package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunListener;
import stau.metro.run.MetricsRunner;
import stau.metro.run.RunHistory;
import stau.metro.run.RunningScopes;

import javax.swing.*;
import java.util.function.Supplier;

/**
 * Calculates the scope and the profile of the view again and shows the new run. Not dumb-aware: the run needs the
 * indexes.
 */
abstract class RecalculateAction extends AnAction {

    protected final MetricsView view;
    private final Project project;

    RecalculateAction(@NotNull MetricsView view, @NotNull Project project, @NotNull Supplier<String> text,
                      @NotNull Supplier<String> description, @NotNull Icon icon) {
        super(text, description, icon);
        this.view = view;
        this.project = project;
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
        event.getPresentation().setEnabled(!view.isCalculating()
                && (scope == null || !RunningScopes.getInstance(project).isRunning(scope)));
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
        view.setCalculating(true);
        new MetricsRunner(project, scope) {

            @Override
            public void onEnd() {
                view.setCalculating(false);
            }

            @Override
            public void onFinish() {
                metricsRun.setOrigin(profile, scope);
                RunHistory.getInstance(project).saveInBackground(metricsRun);
                // The run is kept in the history all the same; a tab closed meanwhile shows nothing
                if (view.isOpen()) {
                    show(metricsRun);
                }
                // last, as Calculate Metrics does, and not a run without results, which the history does not keep
                if (metricsRun.hasResults()) {
                    MetricsRunListener.publish(project, metricsRun, profile);
                }
            }
        }.execute(profile, metricsRun);
    }
}
