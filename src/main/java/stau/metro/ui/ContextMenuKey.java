package stau.metro.ui;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionWrapper;
import com.intellij.openapi.actionSystem.CustomShortcutSet;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

import javax.swing.JComponent;

/// Alt+Enter opens the context menu of a table, a tree or a list at its selected row, which is what the platform calls
/// Show Context Menu. Its own shortcut, Shift+F10, is not in the keymaps of macOS, where the menu could not be opened
/// with the keyboard. Alt+Enter is the key of the actions on something in the editor, where it does not reach these
/// components.
public final class ContextMenuKey {

    private static final @NonNls String SHOW_CONTEXT_MENU = "ShowPopupMenu";

    private ContextMenuKey() {
    }

    /// @param component what has the menu, in a mouse listener as the platform's `PopupHandler`
    public static void install(@NotNull JComponent component) {
        final AnAction action = ActionManager.getInstance().getAction(SHOW_CONTEXT_MENU);
        if (action != null) {
            // a wrapper, as the shortcut would replace that of the action itself everywhere
            new AnActionWrapper(action).registerCustomShortcutSet(CustomShortcutSet.fromString("alt ENTER"), component);
        }
    }
}
