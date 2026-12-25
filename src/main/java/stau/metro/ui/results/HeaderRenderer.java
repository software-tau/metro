package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.ui.ColoredTableCellRenderer;
import com.intellij.ui.SimpleTextAttributes;
import org.intellij.lang.annotations.MagicConstant;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.LiteralText;

import javax.swing.*;

/// The header of a column of a results table: its name, aligned as the cells under it, with an arrow when the rows are
/// sorted by it, and the help of the metric as its tooltip. When they are sorted by the change of its values in a
/// comparison, the name is followed by "Δ", or "Δ%" for the relative change. In the default order, which no column has
/// an arrow for, that of the elements says "worst first".
class HeaderRenderer extends ColoredTableCellRenderer {

    // After the name of a column the rows are sorted by the change of, or by the relative change of
    private static final String CHANGE_MARK = " \u0394";
    private static final String RELATIVE_CHANGE_MARK = " \u0394%";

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
        final int modelColumn = column < 0 ? -1 : table.convertColumnIndexToModel(column);
        final boolean worstFirst = modelColumn >= 0 && model.isElementColumn(modelColumn) && model.isWorstFirst();
        setToolTipText(worstFirst ? LiteralText.html(MetroBundle.message("ui.table.worst.first.hint")) : toolTipText);
        final boolean sorted = modelColumn >= 0 && modelColumn == model.getSortColumn();
        if (sorted) {
            setIcon(model.isAscending() ? AllIcons.General.ArrowUp : AllIcons.General.ArrowDown);
            setIconOnTheRight(true);
        }
        final String name = value == null ? "" : value.toString();
        append(name, SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES);
        if (worstFirst) {
            append(worstFirst(name).substring(name.length()), SimpleTextAttributes.GRAYED_ATTRIBUTES);
        }
        if (sorted && model.getSortBy() != MetricTableModel.SortBy.VALUE) {
            append(model.getSortBy() == MetricTableModel.SortBy.RELATIVE_CHANGE ? RELATIVE_CHANGE_MARK : CHANGE_MARK,
                    SimpleTextAttributes.GRAYED_BOLD_ATTRIBUTES);
        }
    }

    /// The name of the column of the elements in a table in its default order: "Class · worst first".
    static @NotNull @Nls String worstFirst(@NotNull String name) {
        return MetroBundle.message("summary.joined", name, MetroBundle.message("ui.table.worst.first"));
    }
}
