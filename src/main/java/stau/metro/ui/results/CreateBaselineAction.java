package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.wm.ToolWindowManager;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;

/// Create Baseline from This Run: accepts every value of the run of the view beyond a threshold of its profile, so
/// that the Summary shows only what is new or worse from then on ([ProjectBaseline#createFrom]).
class CreateBaselineAction extends DumbAwareAction {

    private final MetricsView view;
    private final Project project;

    CreateBaselineAction(@NotNull MetricsView view, @NotNull Project project) {
        super(MetroBundle.messagePointer("baseline.create.action"),
                MetroBundle.messagePointer("baseline.create.hint"), AllIcons.Actions.Checked);
        this.view = view;
        this.project = project;
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        event.getPresentation().setEnabled(ProjectBaseline.isAvailable(project) && view.getCurrentRun() != null
                && view.getCurrentProfile() != null && !view.isCalculating());
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final MetricsRun run = view.getCurrentRun();
        final MetricsProfile profile = view.getCurrentProfile();
        if (run == null || profile == null || !ProjectBaseline.isAvailable(project)) {
            return;
        }
        // the views of the project follow the change (BaselineListener)
        final int accepted = ProjectBaseline.getInstance(project).createFrom(run, profile);
        ToolWindowManager.getInstance(project).notifyByBalloon(MetricsView.TOOL_WINDOW_ID, MessageType.INFO,
                MetroBundle.message("baseline.created", NumberTexts.formatCount(accepted), ProjectBaseline.FILE_NAME));
    }
}
