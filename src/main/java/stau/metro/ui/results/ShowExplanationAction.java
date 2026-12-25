package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.help.RowContext;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.ui.help.ExplanationDialog;

import javax.swing.*;

/// Explain This Metric: the explanation of the metric of a column of the table, with the thresholds of the profile of
/// the results and, from a cell, the value of the element of its row; nothing once the table no longer has the column.
class ShowExplanationAction extends DumbAwareAction {

    private final Project project;
    private final JTable table;
    private final String columnId;
    private final @Nullable String element;

    /// @param element the key of the row of the cell the menu was opened on; `null` from the header of the column
    ShowExplanationAction(final Project project, final JTable table, final String columnId,
                          final @Nullable String element) {
        super(MetroBundle.message("ui.explanation.open-action"));
        this.project = project;
        this.table = table;
        this.columnId = columnId;
        this.element = element;
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public void actionPerformed(@NotNull final AnActionEvent e) {
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final int modelColumn = model.columnOf(columnId);
        if (modelColumn < 0) {
            return;
        }
        final MetricInstance instance = model.getMetricForColumn(modelColumn);
        new ExplanationDialog(project).show(instance, row(model, instance), model::thresholdsOf);
    }

    // The element and the value it has now; none from a header, nor for an element without a value of the metric, as
    // one that only the snapshot compared with has
    private @Nullable RowContext row(final MetricTableModel model, final MetricInstance instance) {
        if (element == null) {
            return null;
        }
        final Double value = model.getResults().getValueForMetric(instance.getMetric(), element);
        return value == null ? null
                : RowContext.of(instance, model.getElementText(model.getRowOfMeasuredObject(element), element), value);
    }
}
