package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

/// The button of the toolbar of the results that opens what changes the project baseline as a whole, which is done
/// once in a while: creating it, and removing the acceptances of the elements that are gone. Accepting one value is in
/// the menus of the rows. Setting up continuous integration, where the baseline pays off, is here too: it is what comes
/// after creating one for the team.
final class BaselineGroup extends ToolbarPopupGroup {

    BaselineGroup(@NotNull MetricsView view, @NotNull Project project) {
        super("baseline.group.action", "baseline.group.hint", AllIcons.Actions.Checked);
        add(new CreateBaselineAction(view, project));
        add(new RemoveMissingAcceptancesAction(view, project));
        addSeparator();
        add(ActionManager.getInstance().getAction(BaselineFromRun.SET_UP_CI_ACTION));
    }
}
