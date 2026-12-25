package stau.metro.ui.results;

import com.intellij.ide.BrowserUtil;
import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.JBPanelWithEmptyText;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.settings.StauMetroConfigurable;
import stau.metro.ui.UserHelp;

/// What the tool window shows while it has no results: what the plugin does, and links to calculate the metrics, to the
/// user help and to the settings of the plugin.
final class EmptyResultsPanel extends JBPanelWithEmptyText {

    @NonNls
    static final String CALCULATE_ACTION_ID = "StauMetro.CalculateMetrics";

    EmptyResultsPanel() {
        getEmptyText()
                .setText(MetroBundle.message("toolwindow.empty.text"))
                .appendLine(MetroBundle.message("action.StauMetro.CalculateMetrics.text"),
                        SimpleTextAttributes.LINK_ATTRIBUTES, event -> calculate())
                .appendLine(MetroBundle.message("toolwindow.empty.help"),
                        SimpleTextAttributes.LINK_ATTRIBUTES, event -> BrowserUtil.browse(UserHelp.frontPage()))
                .appendLine(MetroBundle.message("toolwindow.empty.settings"),
                        SimpleTextAttributes.LINK_ATTRIBUTES, event -> ShowSettingsUtil.getInstance()
                                .showSettingsDialog(project(), StauMetroConfigurable.class));
    }

    // While the IDE indexes the action is disabled, and the platform runs a disabled action without a word: the link
    // says why nothing opens
    void calculate() {
        final Project project = project();
        if (project != null && DumbService.isDumb(project)) {
            ToolWindowManager.getInstance(project).notifyByBalloon(MetricsView.TOOL_WINDOW_ID, MessageType.INFO,
                    MetroBundle.message("toolwindow.empty.indexing"));
            return;
        }
        final AnAction action = ActionManager.getInstance().getAction(CALCULATE_ACTION_ID);
        if (action != null) {
            ActionManager.getInstance().tryToExecute(action, null, this, ActionPlaces.TOOLWINDOW_CONTENT, true);
        }
    }

    // That of the tool window the panel is in
    private @Nullable Project project() {
        return CommonDataKeys.PROJECT.getData(DataManager.getInstance().getDataContext(this));
    }
}
