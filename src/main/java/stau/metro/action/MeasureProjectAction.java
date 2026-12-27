package stau.metro.action;

import com.intellij.analysis.AnalysisScope;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.RunningScopes;

/// Measure Whole Project: calculates the metrics of the whole project, with its tests, and the profile that Calculate
/// Metrics... would propose, with nothing to choose. It is what the tool window offers first and what the tab of the
/// current file links to; it can also be found by its name, or given a shortcut. It is not in the Code menu, where
/// Calculate Metrics... does the same in two clicks.
///
/// Every row of the results shows, also when the last ones were left with only those beyond a threshold: whoever asks
/// for the whole project has not asked for a filter. The calculation can be repeated, as one from the dialog.
///
/// Dumb-aware: a run waits by itself for the indexes, and says so in its progress. Disabled while the whole project is
/// being measured already.
public final class MeasureProjectAction extends DumbAwareAction implements TooltipDescriptionProvider {

    public MeasureProjectAction() {
        super(MetroBundle.messagePointer("action.StauMetro.MeasureProject.text"),
                MetroBundle.messagePointer("action.StauMetro.MeasureProject.description"), AllIcons.Actions.Execute);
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
        final boolean running = project != null && RunningScopes.getInstance(project).isRunningWholeProject();
        presentation.setText(MetroBundle.message("action.StauMetro.MeasureProject.text"));
        presentation.setDescription(MetroBundle.message(running ? "measure.already-running"
                : "action.StauMetro.MeasureProject.description"));
        presentation.setEnabled(project != null && !running);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final Project project = event.getProject();
        final MetricsProfile profile = project == null ? null
                : MetricsProfileRepository.getInstance().getSelectedProfile(project);
        if (profile == null) {
            return;
        }
        FileDocumentManager.getInstance().saveAllDocuments();
        MetricsLauncher.launch(project, new AnalysisScope(project), profile, false);
    }
}
