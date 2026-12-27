package stau.metro.ui.file;

import org.jetbrains.annotations.NotNull;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.KeyboardFocusManager;
import java.util.function.Supplier;

/// The keyboard focus of a tab whose content changes by itself, as when a comparison ends.
final class TabFocus {

    private TabFocus() {
    }

    /// Changes what the tab shows. If what had the focus in it is gone with the change, the focus goes to what gets it
    /// with the tab, instead of out of it; who is working somewhere else is left alone.
    static void keep(@NotNull JComponent tab, @NotNull Supplier<JComponent> preferred, @NotNull Runnable change) {
        final Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        final boolean inside = isIn(tab, owner);
        change.run();
        if (inside && !(isIn(tab, owner) && owner.isShowing())) {
            preferred.get().requestFocusInWindow();
        }
    }

    private static boolean isIn(JComponent tab, Component owner) {
        return owner != null && SwingUtilities.isDescendingFrom(owner, tab);
    }
}
