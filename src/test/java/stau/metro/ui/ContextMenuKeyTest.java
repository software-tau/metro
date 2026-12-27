package stau.metro.ui;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionWrapper;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.CustomShortcutSet;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.PopupHandler;
import com.intellij.ui.popup.PopupFactoryImpl;
import com.intellij.ui.table.JBTable;

import javax.swing.table.DefaultTableModel;
import java.awt.Component;
import java.awt.Point;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

public class ContextMenuKeyTest extends BasePlatformTestCase {

    private static final CustomShortcutSet ALT_ENTER = CustomShortcutSet.fromString("alt ENTER");

    public void testAltEnterShowsTheContextMenuOfTheComponentAndOnlyThere() {
        final AnAction platform = ActionManager.getInstance().getAction("ShowPopupMenu");
        final List<?> before = List.of(platform.getShortcutSet().getShortcuts());
        final JBTable table = new JBTable(new DefaultTableModel(5, 2));
        ContextMenuKey.install(table);

        final List<AnAction> installed = ActionUtil.getActions(table);
        assertEquals(1, installed.size());
        assertSame(platform, ((AnActionWrapper) installed.getFirst()).getDelegate());
        assertEquals(List.of(ALT_ENTER.getShortcuts()), List.of(installed.getFirst().getShortcutSet().getShortcuts()));
        assertEquals("the shortcut of the platform stays", before, List.of(platform.getShortcutSet().getShortcuts()));
    }

    // The platform asks its factory of popups for the place, and sends a press of the right button there. The factory of
    // the tests always says the corner, so the one of the IDE is asked
    public void testTheMenuOpensAtTheSelectedRow() {
        final List<Integer> rows = new ArrayList<>();
        final JBTable table = new JBTable(new DefaultTableModel(5, 2));
        table.addMouseListener(new PopupHandler() {
            @Override
            public void invokePopup(Component component, int x, int y) {
                rows.add(table.rowAtPoint(new Point(x, y)));
            }
        });
        table.setSize(200, 5 * table.getRowHeight());
        table.doLayout();
        ContextMenuKey.install(table);
        for (int row : new int[]{0, 3, 4}) {
            table.setRowSelectionInterval(row, row);
            final Point place = new PopupFactoryImpl().guessBestPopupLocation(table).getOriginalPoint();
            table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_PRESSED, 0, 0,
                    place.x, place.y, 1, true, MouseEvent.BUTTON3));
        }
        assertEquals(List.of(0, 3, 4), rows);
    }
}
