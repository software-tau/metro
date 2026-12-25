package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;

/// Calculate Metrics... in the header of the tool window, where it stays once there are results: each calculation
/// opens another tab. It runs the action of the Code menu, and is another one only to have an icon, which that action
/// would show in the menus too.
final class NewCalculationAction extends AnAction implements TooltipDescriptionProvider {

    NewCalculationAction() {
        super(MetroBundle.messagePointer("action.StauMetro.CalculateMetrics.text"),
                MetroBundle.messagePointer("action.StauMetro.CalculateMetrics.description"), AllIcons.General.Add);
        final AnAction calculate = calculate();
        if (calculate != null) {
            copyShortcutFrom(calculate);
        }
    }

    private static @Nullable AnAction calculate() {
        return ActionManager.getInstance().getAction(EmptyResultsPanel.CALCULATE_ACTION_ID);
    }

    // As the action it runs, which looks at the files of the context
    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        final Presentation presentation = event.getPresentation();
        presentation.setText(MetroBundle.message("action.StauMetro.CalculateMetrics.text"));
        presentation.setDescription(MetroBundle.message("action.StauMetro.CalculateMetrics.description"));
        final AnAction calculate = calculate();
        presentation.setEnabled(calculate != null);
        if (calculate != null) {
            ActionUtil.updateAction(calculate, event);
        }
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final AnAction calculate = calculate();
        if (calculate != null) {
            ActionUtil.performAction(calculate, event);
        }
    }
}
