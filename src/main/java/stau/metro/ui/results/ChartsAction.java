package stau.metro.ui.results;

import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.extensions.PluginId;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.IconLoader;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

import javax.swing.*;

/// Charts... in the toolbar of the results: opens the charts of the selected column of a table, or else of its first
/// column that has them; in the Summary, those of the worst metric of the selected hot spot.
///
/// An IDE without charts ([ChartsProvider]) has no such button, as nothing there would make it work. Only when it has
/// the Charts plugin and it is disabled the button is there, disabled, and says so.
class ChartsAction extends DumbAwareAction implements TooltipDescriptionProvider {

    // The plugin of the IDE that has the charts from 2026.3 on; before, they are a module of the IDE itself
    private static final PluginId CHARTS_PLUGIN = PluginId.getId("com.intellij.platform.charts");
    private static final Icon ICON = IconLoader.getIcon("/icons/charts.svg", ChartsAction.class);

    private final MetricsView view;
    private final Project project;

    ChartsAction(@NotNull MetricsView view, @NotNull Project project) {
        super(MetroBundle.messagePointer("charts.action"),
                MetroBundle.messagePointer("action.StauMetro.ShowCharts.description"), ICON);
        this.view = view;
        this.project = project;
    }

    /// Whether the IDE has charts, or would have them with its Charts plugin enabled.
    static boolean isOffered() {
        return ChartsProvider.getInstance() != null || PluginManagerCore.isDisabled(CHARTS_PLUGIN);
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        final Presentation presentation = event.getPresentation();
        final ChartsProvider charts = ChartsProvider.getInstance();
        final boolean available = charts != null && view.getMetricsDisplay().columnToChart(charts) != null;
        presentation.setVisible(isOffered());
        presentation.setEnabled(available);
        presentation.setDescription(MetroBundle.message(available ? "action.StauMetro.ShowCharts.description"
                : charts == null ? "charts.action.plugin-disabled"
                : view.getSelectedLevel() == null ? "charts.action.no-selection" : "charts.action.none"));
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final ChartsProvider charts = ChartsProvider.getInstance();
        final MetricsDisplay.ChartedColumn column =
                charts == null ? null : view.getMetricsDisplay().columnToChart(charts);
        if (column != null) {
            ShowChartsAction.show(project, column.table(), column.columnId(), charts);
        }
    }
}
