package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

/// The button of the toolbar of the results that opens what changes the project baseline as a whole, which is done
/// once in a while: creating it, and removing the acceptances of the elements that are gone. Accepting one value is in
/// the menus of the rows.
final class BaselineGroup extends DefaultActionGroup implements DumbAware, TooltipDescriptionProvider {

    BaselineGroup(@NotNull MetricsView view, @NotNull Project project) {
        super(new CreateBaselineAction(view, project), new RemoveMissingAcceptancesAction(view, project));
        setPopup(true);
        getTemplatePresentation().setText(MetroBundle.messagePointer("baseline.group.action"));
        getTemplatePresentation().setDescription(MetroBundle.messagePointer("baseline.group.hint"));
        getTemplatePresentation().setIcon(AllIcons.Actions.Checked);
    }

    // The text and the description follow the language of the plugin, not the one of the IDE
    @Override
    public void update(@NotNull AnActionEvent event) {
        event.getPresentation().setText(MetroBundle.message("baseline.group.action"));
        event.getPresentation().setDescription(MetroBundle.message("baseline.group.hint"));
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }
}
