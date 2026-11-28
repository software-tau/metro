package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import java.awt.*;

/**
 * Selects an element in the results table, whatever its current sort order.
 */
final class ResultsTableNavigator {

    private ResultsTableNavigator() {
    }

    /**
     * @return false if the table has no row for the element (it was updated, filtered or has another model)
     */
    static boolean select(@NotNull JTable table, @NotNull String element) {
        if (!(table.getModel() instanceof MetricTableModel model)) {
            return false;
        }
        final int row = model.getRowOfMeasuredObject(element);
        if (row < 0) {
            return false;
        }
        final int viewRow = table.convertRowIndexToView(row);
        if (viewRow < 0) {
            return false;
        }
        table.setRowSelectionInterval(viewRow, viewRow);
        table.scrollRectToVisible(table.getCellRect(viewRow, 0, true));
        return true;
    }

    /**
     * @return false as {@link #select}; when the element is found and the table sits inside a {@link JTabbedPane}
     * (each level's table is one tab), that tab is also brought to the front
     */
    static boolean selectAndReveal(@NotNull JTable table, @NotNull String element) {
        if (!select(table, element)) {
            return false;
        }
        final JTabbedPane tabbedPane = (JTabbedPane) SwingUtilities.getAncestorOfClass(JTabbedPane.class, table);
        if (tabbedPane != null) {
            tabbedPane.setSelectedComponent(tabOf(tabbedPane, table));
        }
        return true;
    }

    private static @NotNull Component tabOf(@NotNull JTabbedPane tabbedPane, @NotNull JTable table) {
        Component tab = table;
        while (tab.getParent() != tabbedPane) {
            tab = tab.getParent();
        }
        return tab;
    }
}
