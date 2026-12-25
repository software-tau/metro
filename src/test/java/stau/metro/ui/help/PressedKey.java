package stau.metro.ui.help;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.KeyboardShortcut;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.testFramework.TestActionEvent;
import org.jetbrains.annotations.NotNull;

import javax.swing.JComponent;
import java.util.Arrays;

/// A key pressed in a component, for the tests, which have no window with the focus.
public final class PressedKey {

    private PressedKey() {
    }

    /// Runs what the component has registered for the key, if it is enabled, as the IDE does before the key gets to
    /// Swing.
    ///
    /// @param key the key as [KeyboardShortcut#fromString] takes it: `TAB`, `shift TAB`
    /// @return whether something took the key; when nothing did, it does what it does in any component
    public static boolean in(@NotNull JComponent component, @NotNull String key) {
        final KeyboardShortcut shortcut = KeyboardShortcut.fromString(key);
        for (final AnAction action : ActionUtil.getActions(component)) {
            if (Arrays.asList(action.getShortcutSet().getShortcuts()).contains(shortcut)) {
                final AnActionEvent event = TestActionEvent.createTestEvent(action);
                action.update(event);
                if (event.getPresentation().isEnabled()) {
                    action.actionPerformed(event);
                    return true;
                }
            }
        }
        return false;
    }
}
