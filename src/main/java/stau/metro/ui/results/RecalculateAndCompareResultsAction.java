package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.AnAction;
import org.jetbrains.annotations.NotNull;

/// Recalculate and Compare, from the keyboard or Find Action. Not dumb-aware, like the toolbar action.
public final class RecalculateAndCompareResultsAction extends ResultsViewAction {

    public RecalculateAndCompareResultsAction() {
        super("StauMetro.RecalculateAndCompare");
    }

    @Override
    @NotNull AnAction targetIn(@NotNull MetricsView view) {
        return view.updateWithDiffAction();
    }
}
