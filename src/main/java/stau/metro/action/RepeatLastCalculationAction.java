package stau.metro.action;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.RunningScopes;
import stau.metro.settings.StauMetroConfig;

/// Repeat Last Calculation: calculates again, with no dialog, the scope and the profile of the last calculation of
/// the project. A scope of changed files lists the files again, so it measures the files changed now. Not dumb-aware:
/// the run needs the indexes, as Calculate Metrics does. The description of the disabled action says why.
public class RepeatLastCalculationAction extends AnAction implements TooltipDescriptionProvider {

    public RepeatLastCalculationAction() {
        super(MetroBundle.messagePointer("action.StauMetro.RepeatLastCalculation.text"),
                MetroBundle.messagePointer("action.StauMetro.RepeatLastCalculation.description"),
                AllIcons.Actions.Rerun);
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    // The text and the description follow the language of the plugin, not the one of the IDE. Disabled while a run of
    // the last scope lasts: two runs must not work on the same scope object at once (a run that starts all the same,
    // as the action was enabled a moment before, calculates nothing and says so)
    @Override
    public void update(@NotNull AnActionEvent event) {
        final Project project = event.getProject();
        final Presentation presentation = event.getPresentation();
        presentation.setText(MetroBundle.message("action.StauMetro.RepeatLastCalculation.text"));
        final LastCalculation.Request last = project == null ? null : LastCalculation.getInstance(project).get();
        final boolean indexing = project != null && DumbService.isDumb(project);
        final boolean running = last != null && RunningScopes.getInstance(project).isRunning(last.scope());
        presentation.setEnabled(last != null && !indexing && !running);
        presentation.setDescription(MetroBundle.message(last == null ? "repeat.nothing"
                : running ? "scope.already.running" : indexing ? "ui.rerun.indexing"
                : "action.StauMetro.RepeatLastCalculation.description"));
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
            MetricsLauncher.tell(project, deleted(last.profile()));
            return;
        }
        FileDocumentManager.getInstance().saveAllDocuments();
        MetricsLauncher.launch(project, last.scope(), profile, StauMetroConfig.getInstance().isShowOnlyWarnings());
    }

    // The balloon that shows it reads HTML
    static @NotNull @Nls String deleted(@NotNull MetricsProfile profile) {
        return MetroBundle.message("repeat.profile.deleted", StringUtil.escapeXmlEntities(profile.getName()));
    }
}
