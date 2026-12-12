package stau.metro.ui.results;

import com.intellij.openapi.project.Project;
import com.intellij.ui.PopupHandler;
import javax.swing.*;
import javax.swing.table.JTableHeader;
import java.awt.*;
import java.awt.event.MouseEvent;

/// The mouse on the header of a results table: a click sorts by the values of the column (the other way when it already
/// sorts by them; the first time, and after a sort by their change, high to low unless higher values of the metric are
/// better), and the popup menu offers the actions of the column.
class MetricTableHeaderMouseListener extends PopupHandler {

    private final Project project;
    private final JTable table;

    MetricTableHeaderMouseListener(final Project project, final JTable table) {
        this.project = project;
        this.table = table;
    }

    @Override
    public void mouseClicked(final MouseEvent e) {
        if (e.getButton() != MouseEvent.BUTTON1 || e.isPopupTrigger()) {
            return;
        }
        final int column = table.getColumnModel().getColumnIndexAtX(e.getX());
        if (column < 0) {
            return;
        }
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final int modelColumn = table.convertColumnIndexToModel(column);
        final boolean sortedByColumn = model.getSortColumn() == modelColumn
                && model.getSortBy() == MetricTableModel.SortBy.VALUE;
        ColumnMenu.sort(table, column, sortedByColumn ? !model.isAscending() : model.sortsAscendingFirst(modelColumn));
    }

    @Override
    public void invokePopup(final Component component, final int x, final int y) {
        final JTableHeader header = table.getTableHeader();
        final int column = header.columnAtPoint(new Point(x, y));
        if (column < 0) {
            return;
        }
        table.setColumnSelectionInterval(column, column);
        ColumnMenu.show(ColumnMenu.create(project, table, column), component, x, y);
    }
}
