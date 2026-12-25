package stau.metro.screenshots;

import com.intellij.codeInsight.hint.HintManager;
import com.intellij.ide.IdeEventQueue;
import com.intellij.openapi.ui.DialogWrapperDialog;
import org.jetbrains.annotations.NotNull;

import javax.swing.JFrame;
import javax.swing.JLayeredPane;
import javax.swing.MenuSelectionManager;
import java.awt.Component;
import java.awt.Frame;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

/// The popups, menus and tooltips of a window, which the shots open with the mouse as a user would. The events of the
/// mouse go straight to the component, so the pointer of the machine does not move.
final class Popups {

    private Popups() {
    }

    /// The popups, menus and tooltips that are showing over a window in windows of their own. The ones that fit in the
    /// window may be part of it instead, and are painted with it.
    static @NotNull List<Window> over(@NotNull Window owner) {
        final List<Window> popups = new ArrayList<>();
        for (Window window : Window.getWindows()) {
            if (window.isShowing() && !(window instanceof Frame) && !(window instanceof DialogWrapperDialog)
                    && isOwnedBy(window, owner) && window.getWidth() > 1 && window.getHeight() > 1) {
                popups.add(window);
            }
        }
        return popups;
    }

    /// The tooltips and hints that are showing over the window as part of it, which are painted with it.
    static @NotNull List<Component> within(@NotNull JFrame window) {
        final JLayeredPane layers = window.getLayeredPane();
        final List<Component> popups = new ArrayList<>();
        for (Component component : layers.getComponents()) {
            if (component != window.getContentPane() && layers.getLayer(component) > JLayeredPane.DEFAULT_LAYER
                    && component.isShowing() && component.getWidth() > 1 && component.getHeight() > 1) {
                popups.add(component);
            }
        }
        return popups;
    }

    private static boolean isOwnedBy(@NotNull Window window, @NotNull Window owner) {
        for (Window each = window.getOwner(); each != null; each = each.getOwner()) {
            if (each == owner) {
                return true;
            }
            // Those of a dialog over the window are of the dialog
            if (each instanceof DialogWrapperDialog) {
                return false;
            }
        }
        return false;
    }

    /// Closes the popups, the menus and the hints of the editor.
    static void closeAll() {
        MenuSelectionManager.defaultManager().clearSelectedPath();
        IdeEventQueue.getInstance().getPopupManager().closeAllPopups();
        HintManager.getInstance().hideAllHints();
    }

    /// The mouse comes to rest on that point of the component.
    static void hover(@NotNull Component component, @NotNull Point at) {
        send(component, MouseEvent.MOUSE_ENTERED, at, 0, MouseEvent.NOBUTTON, false);
        send(component, MouseEvent.MOUSE_MOVED, at, 0, MouseEvent.NOBUTTON, false);
    }

    /// The mouse leaves the component.
    static void leave(@NotNull Component component) {
        send(component, MouseEvent.MOUSE_EXITED, new Point(-1, -1), 0, MouseEvent.NOBUTTON, false);
    }

    /// A click on that point of the component.
    static void click(@NotNull Component component, @NotNull Point at) {
        click(component, at, 0);
    }

    /// A click with the key that follows links pressed: Cmd on macOS and Ctrl on the other systems.
    static void linkClick(@NotNull Component component, @NotNull Point at) {
        final int modifiers = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        send(component, MouseEvent.MOUSE_MOVED, at, modifiers, MouseEvent.NOBUTTON, false);
        click(component, at, modifiers);
    }

    private static void click(@NotNull Component component, @NotNull Point at, int modifiers) {
        send(component, MouseEvent.MOUSE_PRESSED, at, modifiers | InputEvent.BUTTON1_DOWN_MASK, MouseEvent.BUTTON1,
                false);
        send(component, MouseEvent.MOUSE_RELEASED, at, modifiers, MouseEvent.BUTTON1, false);
        send(component, MouseEvent.MOUSE_CLICKED, at, modifiers, MouseEvent.BUTTON1, false);
    }

    /// The click that opens the menu of that point of the component.
    static void menuClick(@NotNull Component component, @NotNull Point at) {
        send(component, MouseEvent.MOUSE_PRESSED, at, InputEvent.BUTTON3_DOWN_MASK, MouseEvent.BUTTON3, true);
    }

    private static void send(@NotNull Component component, int id, @NotNull Point at, int modifiers, int button,
                             boolean popupTrigger) {
        component.dispatchEvent(new MouseEvent(component, id, System.currentTimeMillis(), modifiers, at.x, at.y,
                button == MouseEvent.NOBUTTON ? 0 : 1, popupTrigger, button));
    }
}
