package stau.metro.ui.file;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.ui.PopupHandler;
import com.intellij.ui.components.JBList;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import stau.metro.ui.ContextMenuKey;

import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;

/// The clicks on the rows of a list, which the platform selects with the left button only, and its menu, which the
/// keyboard asks for too ([ContextMenuKey]).
abstract class RowMouse extends PopupHandler {

    /// How far from the start of the row the menu that the keyboard asks for opens.
    private static final int MENU_INDENT = 24;

    private final JBList<?> list;

    RowMouse(@NotNull JBList<?> list) {
        this.list = list;
        ContextMenuKey.install(list);
    }

    abstract void clicked(@NotNull MouseEvent event);

    abstract @NotNull DefaultActionGroup menu();

    @Override
    public void invokePopup(Component component, int x, int y) {
        if (rowAt(new Point(x, y)) >= 0) {
            list.setSelectedIndex(rowAt(new Point(x, y)));
            ActionManager.getInstance().createActionPopupMenu(ActionPlaces.TOOLWINDOW_POPUP, menu())
                    .getComponent().show(component, x, y);
        }
    }

    // For the keyboard the platform makes a press of its own, without a button that is down, where it guesses that the
    // selected row is: with that row out of view it would be the menu of another one
    @Override
    public void mousePressed(MouseEvent event) {
        if (event.isPopupTrigger() && event.getModifiersEx() == 0) {
            openMenuOfTheSelectedRow();
            event.consume();
        } else {
            super.mousePressed(event);
        }
    }

    private void openMenuOfTheSelectedRow() {
        if (list.isEmpty()) {
            return;
        }
        final int row = Math.max(0, list.getSelectedIndex());
        list.setSelectedIndex(row);
        list.ensureIndexIsVisible(row);
        final Rectangle cell = list.getCellBounds(row, row);
        invokePopup(list, cell.x + JBUI.scale(MENU_INDENT), cell.y + cell.height / 2);
    }

    @Override
    public void mouseClicked(MouseEvent event) {
        super.mouseClicked(event);
        if (!event.isConsumed() && !event.isPopupTrigger() && SwingUtilities.isLeftMouseButton(event)
                && rowAt(event.getPoint()) >= 0) {
            clicked(event);
        }
    }

    private int rowAt(Point point) {
        final int row = list.locationToIndex(point);
        return row >= 0 && list.getCellBounds(row, row).contains(point) ? row : -1;
    }
}
