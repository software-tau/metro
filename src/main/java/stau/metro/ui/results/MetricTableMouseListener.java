package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.project.Project;
import com.intellij.ui.PopupHandler;
import java.awt.*;
import java.awt.event.MouseEvent;

/// The mouse on the cells of a results table: a double click opens the element of the row, and the popup menu offers
/// the actions of the column under the mouse.
class MetricTableMouseListener extends PopupHandler {

    private final Project project;
    private final ResultsTable table;

    MetricTableMouseListener(final Project project, final ResultsTable table) {
        this.project = project;
        this.table = table;
    }

    @Override
    public void mouseClicked(final MouseEvent e) {
        if (e.getButton() != MouseEvent.BUTTON1 || e.getClickCount() != 2 || e.isPopupTrigger()) {
            return;
        }
        final int row = table.rowAtPoint(e.getPoint());
        if (row >= 0) {
            table.open(row, true);
        }
    }

    @Override
    public void invokePopup(final Component component, final int x, final int y) {
        final Point point = new Point(x, y);
        final int row = table.rowAtPoint(point);
        final int column = table.columnAtPoint(point);
        if (row < 0 || column < 0) {
            return;
        }
        if (!table.isRowSelected(row)) {
            table.setRowSelectionInterval(row, row);
        }
        table.setColumnSelectionInterval(column, column);
        final DefaultActionGroup menu = new DefaultActionGroup();
        menu.add(CopyAction.create(table));
        menu.addSeparator();
        menu.addAll(ColumnMenu.create(project, table, column));
        ColumnMenu.show(menu, component, x, y);
    }
}
