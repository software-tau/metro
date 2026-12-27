package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

/// The button of the toolbar of the results that opens what compares them with earlier ones: the previous run, one
/// chosen in the history or a snapshot, saving the snapshot to compare with later, and ending the comparison.
final class CompareGroup extends ToolbarPopupGroup {

    /// @param withPrevious Compare with Previous Run, `withRun` Choose a Run to Compare With, and `withSnapshot` Compare
    ///                     with Snapshot, which the view also runs for the actions registered by id
    CompareGroup(@NotNull MetricsView view, @NotNull Project project, @NotNull AnAction withPrevious,
                 @NotNull AnAction withRun, @NotNull AnAction withSnapshot) {
        super("ui.compare.group.action", "ui.compare.group.hint", AllIcons.Actions.Diff);
        add(withPrevious);
        add(withRun);
        add(withSnapshot);
        add(new CreateSnapshotAction(view, project));
        addSeparator();
        add(new RemoveDiffAction(view));
    }
}
