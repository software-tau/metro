package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.project.DumbAware;
import org.jetbrains.annotations.NotNull;

/// Compare with Previous Run, from the keyboard or Find Action.
public final class CompareWithPreviousResultsAction extends ResultsViewAction implements DumbAware {

    public CompareWithPreviousResultsAction() {
        super("StauMetro.CompareWithPrevious");
    }

    @Override
    @NotNull AnAction targetIn(@NotNull MetricsView view) {
        return view.compareWithPreviousAction();
    }
}
