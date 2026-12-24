package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.RunHistory;

/**
 * Evolution...: the chart of a column over the runs of the history with the scope and the profile of the
 * results, through the {@link ChartsProvider} of the IDE: the total and the mean of the column, and the value of the
 * element of the selected row when one is selected.
 */
final class ShowEvolutionAction extends DumbAwareAction {

    private final Project project;
    private final ResultsTable table;
    private final String columnId;
    private final ChartsProvider charts;

    ShowEvolutionAction(@NotNull Project project, @NotNull ResultsTable table, @NotNull String columnId,
                        @NotNull ChartsProvider charts) {
        super(MetroBundle.message("evolution.action"));
        this.project = project;
        this.table = table;
        this.columnId = columnId;
        this.charts = charts;
    }

    /**
     * @return whether the column has something to follow: the table shows a run with its date, and the metric has a
     * total or a mean, or a row is selected
     */
    static boolean isAvailable(@NotNull ResultsTable table, int modelColumn) {
        final MetricsRun run = table.run();
        if (run == null || run.getTimestamp() == null) {
            return false;
        }
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final Metric metric = model.getMetricForColumn(modelColumn).getMetric();
        return MetricsResult.hasTotal(metric) || MetricsResult.hasAverage(metric) || table.selectedElement() != null;
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        final MetricsRun run = table.run();
        if (run == null) {
            return;
        }
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final int modelColumn = model.columnOf(columnId);
        if (modelColumn < 0 || model.isElementColumn(modelColumn)) {
            return;
        }
        final Metric metric = model.getMetricForColumn(modelColumn).getMetric();
        final String element = table.selectedElement();
        new Task.Backgroundable(project, MetroBundle.message("evolution.progress")) {
            private @Nullable EvolutionData data = null;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                data = EvolutionCollector.collect(RunHistory.getInstance(project), run, metric, element);
            }

            @Override
            public void onSuccess() {
                // the results tab may have been closed while the runs were read
                if (data == null || project.isDisposed() || !ShowChartsAction.hasResultsTab(project, table)) {
                    return;
                }
                final DialogWrapper dialog = charts.createEvolutionDialog(project, data);
                ShowChartsAction.closeWithResultsTab(project, table, dialog);
                dialog.show();
            }
        }.queue();
    }
}
