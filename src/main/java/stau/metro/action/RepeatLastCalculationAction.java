package stau.metro.action;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.settings.StauMetroConfig;

/// Repeat Last Calculation: calculates again, with no dialog, the scope and the profile of the last calculation of
/// the project. A scope of changed files lists the files again, so it measures the files changed now. Not dumb-aware:
/// the run needs the indexes, as Calculate Metrics does.
public class RepeatLastCalculationAction extends AnAction {

    public RepeatLastCalculationAction() {
        super(MetroBundle.messagePointer("action.StauMetro.RepeatLastCalculation.text"),
                MetroBundle.messagePointer("action.StauMetro.RepeatLastCalculation.description"),
                AllIcons.Actions.Rerun);
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    // The text and the description follow the language of the plugin, not the one of the IDE
    @Override
    public void update(@NotNull AnActionEvent event) {
        final Project project = event.getProject();
        final Presentation presentation = event.getPresentation();
        presentation.setText(MetroBundle.message("action.StauMetro.RepeatLastCalculation.text"));
        presentation.setDescription(MetroBundle.message("action.StauMetro.RepeatLastCalculation.description"));
        presentation.setEnabled(project != null && !DumbService.isDumb(project)
                && LastCalculation.getInstance(project).get() != null);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final Project project = event.getProject();
        final LastCalculation.Request last = project == null ? null : LastCalculation.getInstance(project).get();
        if (last == null) {
            return;
        }
        final MetricsProfile profile = MetricsLauncher.currentVersionOf(last.profile());
        if (profile == null) {
            MetricsLauncher.tell(project, MetroBundle.message("repeat.profile.deleted", last.profile().getName()));
            return;
        }
        FileDocumentManager.getInstance().saveAllDocuments();
        MetricsLauncher.launch(project, last.scope(), profile, StauMetroConfig.getInstance().isShowOnlyWarnings());
    }
}
