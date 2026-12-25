package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAware;
import org.jetbrains.annotations.NotNull;

/// Charts..., from the keyboard or Find Action. As the toolbar action, it is not there in an IDE without charts.
public final class ShowChartsResultsAction extends ResultsViewAction implements DumbAware {

    public ShowChartsResultsAction() {
        super("StauMetro.ShowCharts");
    }

    @Override
    @NotNull AnAction targetIn(@NotNull MetricsView view) {
        return view.chartsAction();
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        super.update(event);
        event.getPresentation().setVisible(ChartsAction.isOffered());
    }
}
