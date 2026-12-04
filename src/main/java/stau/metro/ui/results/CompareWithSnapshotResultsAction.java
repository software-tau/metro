package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.project.DumbAware;
import org.jetbrains.annotations.NotNull;

/// Compare with Snapshot, from the keyboard or Find Action.
public final class CompareWithSnapshotResultsAction extends ResultsViewAction implements DumbAware {

    public CompareWithSnapshotResultsAction() {
        super("StauMetro.CompareWithSnapshot");
    }

    @Override
    @NotNull AnAction targetIn(@NotNull MetricsView view) {
        return view.diffSnapshotAction();
    }
}
