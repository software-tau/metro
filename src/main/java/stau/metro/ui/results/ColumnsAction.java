package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;

/// Columns: the toolbar button that opens the list of the metric columns of the tab selected, to show or hide each one,
/// with Reset Layout. It changes only the layout of the table, which is saved with the profile of the results: not the
/// profile, nor the exports. Not available on the Summary, as the description of the disabled action says.
class ColumnsAction extends DumbAwareAction implements TooltipDescriptionProvider {

    private final MetricsView view;

    ColumnsAction(@NotNull MetricsView view) {
        super(MetroBundle.messagePointer("ui.columns.action"), MetroBundle.messagePointer("ui.columns.hint"),
                AllIcons.Nodes.DataColumn);
        this.view = view;
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        final boolean level = view.getSelectedLevel() != null;
        event.getPresentation().setEnabled(level);
        event.getPresentation().setDescription(
                MetroBundle.message(level ? "ui.columns.hint" : "summary.columns.disabled"));
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final MetricLevel level = view.getSelectedLevel();
        if (level == null) {
            return;
        }
        final DefaultActionGroup group = ColumnMenu.columns(view.getMetricsDisplay().getTable(level), true);
        JBPopupFactory.getInstance()
                .createActionGroupPopup(MetroBundle.message("ui.columns.action"), group, event.getDataContext(),
                        JBPopupFactory.ActionSelectionAid.SPEEDSEARCH, true)
                .showInBestPositionFor(event.getDataContext());
    }
}
