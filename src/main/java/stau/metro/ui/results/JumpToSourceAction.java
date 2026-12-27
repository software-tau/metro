package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.pom.Navigatable;
import com.intellij.util.OpenSourceUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

/// Jump to Source in the menu of the rows of the results and of the map: opens the code of what is selected, as Edit
/// Source and a double click do. It is disabled for what has no code, such as the rows that only a snapshot has.
public final class JumpToSourceAction extends DumbAwareAction {

    public JumpToSourceAction() {
        super(MetroBundle.message("column.jump-to-source"));
        final AnAction editSource = ActionManager.getInstance().getAction(IdeActions.ACTION_EDIT_SOURCE);
        if (editSource != null) {
            copyShortcutFrom(editSource);
        }
    }

    // The table finds the code of its rows when it is asked for, which is not for the EDT
    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        event.getPresentation().setEnabled(event.getData(CommonDataKeys.NAVIGATABLE_ARRAY) != null);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final Navigatable[] targets = event.getData(CommonDataKeys.NAVIGATABLE_ARRAY);
        if (targets != null) {
            OpenSourceUtil.navigate(true, targets);
        }
    }
}
