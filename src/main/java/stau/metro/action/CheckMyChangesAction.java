package stau.metro.action;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.file.MyChangesTab;

/// Check My Changes: compares the metrics of the code changed since the last commit with those that it had there, in the
/// tab My Changes. Not dumb-aware, as it needs the indexes. The description of the disabled action says why.
public final class CheckMyChangesAction extends AnAction implements TooltipDescriptionProvider {

    public CheckMyChangesAction() {
        super(MetroBundle.messagePointer("action.StauMetro.CheckMyChanges.text"),
                MetroBundle.messagePointer("action.StauMetro.CheckMyChanges.description"), AllIcons.Actions.Diff);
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
        presentation.setText(MetroBundle.message("action.StauMetro.CheckMyChanges.text"));
        final boolean available = project != null && MyChangesTab.isAvailable(project);
        final boolean indexing = project != null && DumbService.isDumb(project);
        presentation.setEnabled(available && !indexing);
        presentation.setDescription(MetroBundle.message(project != null && !available ? "changes.no-vcs"
                : indexing ? "ui.rerun.indexing" : "action.StauMetro.CheckMyChanges.description"));
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final Project project = event.getProject();
        if (project != null) {
            MyChangesTab.check(project);
        }
    }
}
