package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.AnAction;
import org.jetbrains.annotations.NotNull;

/// Recalculate, from the keyboard or Find Action. Not dumb-aware, like the toolbar action: the run needs the indexes.
public final class RecalculateResultsAction extends ResultsViewAction {

    public RecalculateResultsAction() {
        super("StauMetro.Recalculate");
    }

    @Override
    @NotNull AnAction targetIn(@NotNull MetricsView view) {
        return view.updateAction();
    }
}
