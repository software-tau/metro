package stau.metro.ui;

import org.jetbrains.annotations.NotNull;

import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.table.TableCellRenderer;
import java.awt.Component;
import java.util.function.IntPredicate;

/// The headers of a table over its cells: those of the columns of numbers at the right, where the numbers end.
public final class HeaderAlignment {

    private HeaderAlignment() {
    }

    /// @param numbers whether a column of the model is of numbers
    public static void install(@NotNull JTable table, @NotNull IntPredicate numbers) {
        final TableCellRenderer renderer = (ignored, value, selected, focused, row, column) ->
                header(table, value, column,
                        column >= 0 && numbers.test(table.convertColumnIndexToModel(column)));
        for (int column = 0; column < table.getColumnCount(); column++) {
            table.getColumnModel().getColumn(column).setHeaderRenderer(renderer);
        }
    }

    // The component of the look and feel is that of every header: each one sets its alignment
    private static Component header(JTable table, Object value, int column, boolean number) {
        final Component header = table.getTableHeader().getDefaultRenderer()
                .getTableCellRendererComponent(table, value, false, false, -1, column);
        if (header instanceof JLabel label) {
            label.setHorizontalAlignment(number ? SwingConstants.RIGHT : SwingConstants.LEFT);
        }
        return header;
    }
}
