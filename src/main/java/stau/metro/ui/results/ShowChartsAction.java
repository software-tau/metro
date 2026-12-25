package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentManager;
import com.intellij.ui.content.ContentManagerEvent;
import com.intellij.ui.content.ContentManagerListener;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.MetricsResult;

import javax.swing.*;
import java.util.function.Function;

/**
 * Opens the charts of a column, through the {@link ChartsProvider} of the IDE. Nothing once the table no longer has the
 * column or its results tab is closed.
 */
class ShowChartsAction extends DumbAwareAction {

    private final Project project;
    private final JTable table;
    private final String columnId;
    private final ChartsProvider charts;

    ShowChartsAction(@NotNull Project project, @NotNull JTable table, @NotNull String columnId,
                     @NotNull ChartsProvider charts) {
        super(MetroBundle.message("charts.action"));
        this.project = project;
        this.table = table;
        this.columnId = columnId;
        this.charts = charts;
    }

    static boolean isAvailable(@NotNull ChartsProvider charts, @NotNull MetricTableModel model, int modelColumn) {
        final Metric metric = model.getMetricForColumn(modelColumn).getMetric();
        return charts.hasCharts(metric, model.hasSnapshotFor(metric));
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    /**
     * @return the id of the column of the table to show the charts of, when it is not asked for one: the selected
     * column, or else the first one from the left that has charts; null when none has
     */
    static @Nullable String columnWithCharts(@NotNull ChartsProvider charts, @NotNull JTable table) {
        if (!(table.getModel() instanceof MetricTableModel model)) {
            return null;
        }
        final int selected = table.getSelectedColumn();
        if (selected >= 0 && selected < table.getColumnCount() && hasCharts(charts, table, model, selected)) {
            return model.getColumnId(table.convertColumnIndexToModel(selected));
        }
        for (int column = 0; column < table.getColumnCount(); column++) {
            if (hasCharts(charts, table, model, column)) {
                return model.getColumnId(table.convertColumnIndexToModel(column));
            }
        }
        return null;
    }

    private static boolean hasCharts(ChartsProvider charts, JTable table, MetricTableModel model, int viewColumn) {
        final int modelColumn = table.convertColumnIndexToModel(viewColumn);
        return !model.isElementColumn(modelColumn) && isAvailable(charts, model, modelColumn);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        show(project, table, columnId, charts);
    }

    /**
     * Opens the charts of a column of the table
     */
    static void show(@NotNull Project project, @NotNull JTable table, @NotNull String columnId,
                     @NotNull ChartsProvider charts) {
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final int modelColumn = model.columnOf(columnId);
        if (modelColumn < 0 || !hasResultsTab(project, table)) {
            return;
        }
        final ChartSource source = new TableChartSource(model, modelColumn, charts::hasCharts);
        final DialogWrapper dialog = charts.createDialog(project, source, element -> navigate(project, table, element),
                pointersOf(model));
        closeWithResultsTab(project, table, dialog);
        dialog.show();
    }

    /**
     * @return what finds the code of an element in the results the table shows now, whatever it shows later
     */
    static @NotNull Function<String, @Nullable SmartPsiElementPointer<?>> pointersOf(@NotNull MetricTableModel model) {
        final MetricsResult results = model.getResults();
        return results::getElementPointerForMeasuredObject;
    }

    /**
     * Selects the element of a chart in the results table, showing the results window and its tab first: a double click
     * in the chart works with the window hidden.
     *
     * @return false if the table no longer has the element, so that the chart says so
     */
    static boolean navigate(@NotNull Project project, @NotNull JTable table, @NotNull String element) {
        final ToolWindow toolWindow = resultsToolWindow(project);
        final Content content = toolWindow == null ? null : resultsTabOf(toolWindow, table);
        if (content == null) {
            return false;
        }
        toolWindow.activate(null);
        toolWindow.getContentManager().setSelectedContent(content, true);
        return ResultsTableNavigator.selectAndReveal(table, element);
    }

    /**
     * @return whether the results tab of the table is open: without it a dialog of the table would find its elements
     * nowhere, and nothing would close it
     */
    static boolean hasResultsTab(@NotNull Project project, @NotNull JTable table) {
        final ToolWindow toolWindow = resultsToolWindow(project);
        return toolWindow != null && resultsTabOf(toolWindow, table) != null;
    }

    /**
     * Closes the dialog when the results tab of its table is closed: its elements are no longer anywhere.
     */
    static void closeWithResultsTab(@NotNull Project project, @NotNull JTable table, @NotNull DialogWrapper dialog) {
        final ToolWindow toolWindow = resultsToolWindow(project);
        final Content content = toolWindow == null ? null : resultsTabOf(toolWindow, table);
        if (content == null) {
            return;
        }
        final ContentManager contentManager = toolWindow.getContentManager();
        final ContentManagerListener listener = new ContentManagerListener() {
            @Override
            public void contentRemoved(@NotNull ContentManagerEvent event) {
                if (event.getContent() == content) {
                    dialog.close(DialogWrapper.CLOSE_EXIT_CODE);
                }
            }
        };
        contentManager.addContentManagerListener(listener);
        Disposer.register(dialog.getDisposable(), () -> contentManager.removeContentManagerListener(listener));
    }

    private static @Nullable ToolWindow resultsToolWindow(@NotNull Project project) {
        return ToolWindowManager.getInstance(project).getToolWindow(MetricsView.TOOL_WINDOW_ID);
    }

    private static @Nullable Content resultsTabOf(@NotNull ToolWindow toolWindow, @NotNull JTable table) {
        for (Content content : toolWindow.getContentManager().getContents()) {
            if (SwingUtilities.isDescendingFrom(table, content.getComponent())) {
                return content;
            }
        }
        return null;
    }
}
