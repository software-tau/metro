package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.help.ExplanationDialog;

import javax.swing.*;

/// Learn More...: the explanation of the metric of a column of the table; nothing once the table no longer has the
/// column.
class ShowExplanationAction extends DumbAwareAction {

    private final Project project;
    private final JTable table;
    private final String columnId;

    ShowExplanationAction(final Project project, final JTable table, final String columnId) {
        super(MetroBundle.message("ui.explanation.open-action"));
        this.project = project;
        this.table = table;
        this.columnId = columnId;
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
        new ExplanationDialog(project).show(model.getMetricForColumn(modelColumn).getMetric());
    }
}
