package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.ui.ColoredTableCellRenderer;
import com.intellij.ui.SimpleTextAttributes;
import org.intellij.lang.annotations.MagicConstant;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import javax.swing.*;

/// The header of a column of a results table: its name, aligned as the cells under it, with an arrow when the rows are
/// sorted by it, and the help of the metric as its tooltip.
class HeaderRenderer extends ColoredTableCellRenderer {

    private final @Nullable String toolTipText;
    private final MetricTableModel model;

    HeaderRenderer(@Nullable final String toolTipText, final MetricTableModel model,
                   @MagicConstant(intValues = {SwingConstants.LEFT, SwingConstants.CENTER, SwingConstants.RIGHT,
                           SwingConstants.LEADING, SwingConstants.TRAILING}) final int alignment) {
        this.toolTipText = toolTipText;
        this.model = model;
        setTextAlign(alignment);
    }

    @Override
    protected void customizeCellRenderer(@NotNull final JTable table, @Nullable final Object value,
                                         final boolean selected, final boolean hasFocus, final int row,
                                         final int column) {
        setToolTipText(toolTipText);
        final int modelColumn = column < 0 ? -1 : table.convertColumnIndexToModel(column);
        if (modelColumn >= 0 && modelColumn == model.getSortColumn()) {
            setIcon(model.isAscending() ? AllIcons.General.ArrowUp : AllIcons.General.ArrowDown);
            setIconOnTheRight(true);
        }
        append(value == null ? "" : value.toString(), SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES);
    }
}
