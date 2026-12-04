package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.JBPanelWithEmptyText;
import org.jetbrains.annotations.NonNls;
import stau.metro.i18n.MetroBundle;

/// What the tool window shows while it has no results: what the plugin does, and a link to calculate the metrics.
final class EmptyResultsPanel extends JBPanelWithEmptyText {

    @NonNls
    static final String CALCULATE_ACTION_ID = "StauMetro.CalculateMetrics";

    EmptyResultsPanel() {
        getEmptyText()
                .setText(MetroBundle.message("toolwindow.empty.text"))
                .appendLine(MetroBundle.message("action.StauMetro.CalculateMetrics.text"),
                        SimpleTextAttributes.LINK_ATTRIBUTES, event -> calculate());
    }

    private void calculate() {
        final AnAction action = ActionManager.getInstance().getAction(CALCULATE_ACTION_ID);
        if (action != null) {
            ActionManager.getInstance().tryToExecute(action, null, this, ActionPlaces.TOOLWINDOW_CONTENT, true);
        }
    }
}
