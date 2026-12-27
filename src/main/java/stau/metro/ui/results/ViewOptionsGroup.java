package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import org.jetbrains.annotations.NotNull;

/// The button of the toolbar of the results that opens how they are shown: grouped or not, with the rows that did not
/// change and with what is accepted, and what a click does. Nothing of it changes what is calculated. The options have
/// no icon, since the mark of the popup that says which are on takes its place.
final class ViewOptionsGroup extends ToolbarPopupGroup {

    ViewOptionsGroup(@NotNull MetricsView view) {
        super("ui.view-options.action", "ui.view-options.hint", AllIcons.Actions.Show);
        add(new ToggleGroupByPackageAction(view));
        add(new ToggleOnlyChangedAction(view));
        add(new ToggleShowAcceptedAction(view));
        add(new ToggleAutoscrollAction());
        addSeparator();
        add(new ColumnsAction(view));
    }
}
