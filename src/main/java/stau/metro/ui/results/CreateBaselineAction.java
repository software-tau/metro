package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;

import javax.swing.Icon;

/// Create Baseline from This Run or, once the project accepts something, Update Baseline with This Run: accepts every
/// value of the run of the view beyond a threshold of its profile, so that the Summary shows only what is new or worse
/// from then on ([BaselineFromRun]).
///
/// Not for a run of the files changed since a reference ([MetricsRun#isPartial]), as `--update-baseline` in the CI
/// command: its packages, modules, file types and project have the values of those files only, which would replace what
/// is accepted of them or remove it. Nor when the file of the acceptances is kept as it is
/// ([ProjectBaseline#isReadOnly]). The description of the disabled action says why.
class CreateBaselineAction extends DumbAwareAction implements TooltipDescriptionProvider {

    private final MetricsView view;
    private final Project project;

    CreateBaselineAction(@NotNull MetricsView view, @NotNull Project project) {
        // without an icon: a check mark, as the button of BaselineGroup has, says in a menu that the option is on
        super(() -> textFor(project), MetroBundle.messagePointer("baseline.create.hint"), (Icon) null);
        this.view = view;
        this.project = project;
    }

    private static @Nls String textFor(Project project) {
        return MetroBundle.message(ProjectBaseline.acceptancesOf(project).isEmpty() ? "baseline.create.action"
                : "baseline.update.action");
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
        event.getPresentation().setText(textFor(project));
        final String description = readOnly ? ProjectBaseline.readOnlyText(project)
                : MetroBundle.message(partial ? "baseline.create.disabled"
                        : view.isCalculating() ? "scope.already.running" : "baseline.create.hint");
        event.getPresentation().setDescription(description);
        // in the popup of BaselineGroup, whose items show this property, not the description
        event.getPresentation().putClientProperty(ActionUtil.TOOLTIP_TEXT, description);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final MetricsRun run = view.getCurrentRun();
        final MetricsProfile profile = view.getCurrentProfile();
        if (run == null || run.isPartial() || profile == null || !ProjectBaseline.isWritable(project)) {
            return;
        }
        BaselineFromRun.create(project, run, profile, true);
    }
}
