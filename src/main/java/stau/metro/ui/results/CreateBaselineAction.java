package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.wm.ToolWindowManager;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;

import java.util.Map;

/// Create Baseline from This Run: accepts every value of the run of the view beyond a threshold of its profile, so
/// that the Summary shows only what is new or worse from then on ([ProjectBaseline#createFrom]). Those of a run of a
/// module or a directory are accepted under the keys of the whole project, looked for under a progress that can be
/// cancelled ([AcceptanceActions#withProjectKeys]).
///
/// Not for a run of the files changed since a reference ([MetricsRun#isPartial]), as `--update-baseline` in the CI
/// command: its packages, modules, file types and project have the values of those files only, which would replace what
/// is accepted of them or remove it. Nor when the file of the acceptances is kept as it is
/// ([ProjectBaseline#isReadOnly]). The description of the disabled action says why.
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
        final MetricsRun run = view.getCurrentRun();
        final boolean partial = run != null && run.isPartial();
        event.getPresentation().setEnabled(ProjectBaseline.isWritable(project) && run != null && !partial
                && view.getCurrentProfile() != null && !view.isCalculating());
        final boolean readOnly = ProjectBaseline.isAvailable(project) && !ProjectBaseline.isWritable(project);
        event.getPresentation().setDescription(readOnly ? ProjectBaseline.readOnlyText()
                : MetroBundle.message(partial ? "baseline.create.disabled" : "baseline.create.hint"));
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final MetricsRun run = view.getCurrentRun();
        final MetricsProfile profile = view.getCurrentProfile();
        if (run == null || run.isPartial() || profile == null || !ProjectBaseline.isWritable(project)) {
            return;
        }
        // a run of a module or a directory does not know the elements of the same name out of it
        AcceptanceActions.withProjectKeys(project, run,
                run.hasKeysOfProject() ? Map.of() : Acceptances.beyondThresholds(run, profile), projectKeys -> {
                    // the views of the project follow the change (BaselineListener)
                    final int accepted = ProjectBaseline.getInstance(project).createFrom(run, profile, projectKeys);
                    ToolWindowManager.getInstance(project).notifyByBalloon(MetricsView.TOOL_WINDOW_ID,
                            MessageType.INFO, createdText(accepted));
                });
    }

    // The formatted number is shown; the plain one chooses the singular or the plural
    static @NotNull @Nls String createdText(int accepted) {
        return MetroBundle.message("baseline.created", NumberTexts.formatCount(accepted), ProjectBaseline.FILE_NAME,
                accepted);
    }
}
