package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.project.DumbAware;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;

/// Columns: the submenu of the view options with the metric columns of the tab selected, to show or hide each one, and
/// Reset Layout. It changes only the layout of the table, which is saved with the profile of the results: not the
/// profile, nor the exports. Not available on the Summary, as the description of the disabled submenu says.
class ColumnsAction extends ActionGroup implements DumbAware, TooltipDescriptionProvider {

    private final MetricsView view;

    ColumnsAction(@NotNull MetricsView view) {
        super(MetroBundle.message("ui.columns.action"), true);
        this.view = view;
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    // The text follows the language of the plugin, which can change while the view stays open
    @Override
    public void update(@NotNull AnActionEvent event) {
        final boolean level = view.getSelectedLevel() != null;
        event.getPresentation().setText(MetroBundle.message("ui.columns.action"));
        event.getPresentation().setEnabled(level);
        ToolbarPopupGroup.describe(event.getPresentation(),
                MetroBundle.message(level ? "ui.columns.hint" : "summary.columns.disabled"));
    }

    @Override
    public AnAction @NotNull [] getChildren(@Nullable AnActionEvent event) {
        final MetricLevel level = view.getSelectedLevel();
        return level == null ? AnAction.EMPTY_ARRAY
                : ColumnMenu.columns(view.getMetricsDisplay().getTable(level), true).getChildActionsOrStubs();
    }
}
