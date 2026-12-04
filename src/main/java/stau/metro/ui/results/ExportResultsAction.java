package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.project.DumbAware;
import org.jetbrains.annotations.NotNull;

/// Export Results, from the keyboard or Find Action.
public final class ExportResultsAction extends ResultsViewAction implements DumbAware {

    public ExportResultsAction() {
        super("StauMetro.ExportResults");
    }

    @Override
    @NotNull AnAction targetIn(@NotNull MetricsView view) {
        return view.exportAction();
    }
}
