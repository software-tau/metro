package stau.metro.action;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.ui.profile.MetricsConfigurationDialog;

/// Metrics Profiles: opens the dialog of the profiles, that of the button of Calculate Metrics, without calculating
/// anything. Cancelling it leaves the selected profile, which the editor may judge with, as it was, or as it was when
/// Apply was last pressed: the dialog sees to it.
public final class MetricsProfilesAction extends DumbAwareAction {

    public MetricsProfilesAction() {
        super(MetroBundle.messagePointer("action.StauMetro.MetricsProfiles.text"),
                MetroBundle.messagePointer("action.StauMetro.MetricsProfiles.description"));
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    // The text and the description follow the language of the plugin, not the one of the IDE
    @Override
    public void update(@NotNull AnActionEvent event) {
        final Presentation presentation = event.getPresentation();
        presentation.setText(MetroBundle.message("action.StauMetro.MetricsProfiles.text"));
        presentation.setDescription(MetroBundle.message("action.StauMetro.MetricsProfiles.description"));
        presentation.setEnabled(event.getProject() != null);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final Project project = event.getProject();
        if (project == null) {
            return;
        }
        new MetricsConfigurationDialog(project, MetricsProfileRepository.getInstance()).show();
    }
}
