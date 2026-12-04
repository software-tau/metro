package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.project.DumbAwareAction;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

/** Copy in the menu of the rows of a results table: the selected rows, with the header row, in the clipboard */
final class CopyAction {
    private CopyAction() {
    }

    static @NotNull AnAction create(@NotNull NavigatableTable table) {
        final AnAction action = new DumbAwareAction(MetroBundle.message("column.copy")) {
            @Override
            public @NotNull ActionUpdateThread getActionUpdateThread() {
                return ActionUpdateThread.EDT;
            }

            @Override
            public void update(@NotNull AnActionEvent event) {
                event.getPresentation().setEnabled(table.getSelectedRowCount() > 0);
            }

            @Override
            public void actionPerformed(@NotNull AnActionEvent event) {
                table.copySelection();
            }
        };
        final AnAction platformCopy = ActionManager.getInstance().getAction(IdeActions.ACTION_COPY);
        if (platformCopy != null) {
            action.copyShortcutFrom(platformCopy);
        }
        return action;
    }
}
