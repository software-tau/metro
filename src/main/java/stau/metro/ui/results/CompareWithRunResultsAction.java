package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.project.DumbAware;
import org.jetbrains.annotations.NotNull;

/// Choose a Run to Compare With..., from Find Action or a shortcut that the user gives it.
public final class CompareWithRunResultsAction extends ResultsViewAction implements DumbAware {

    public CompareWithRunResultsAction() {
        super("StauMetro.CompareWithRun");
    }

    @Override
    @NotNull AnAction targetIn(@NotNull MetricsView view) {
        return view.compareWithRunAction();
    }
}
