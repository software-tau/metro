package stau.metro.ui.results;

import com.intellij.ui.scale.JBUIScale;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.settings.MetricTableSpecification;

import javax.swing.*;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.TableColumnModelEvent;
import javax.swing.event.TableColumnModelListener;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;
import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The columns a results table shows, in which order and how wide, and how that is saved.
 * {@link #rebuilt} runs after every rebuild of the table's columns. A change of the order or the widths is saved in the
 * layout of the profile and told to its other views ({@link TableLayoutListener}).
 */
final class TableColumnLayout implements TableColumnModelListener, PropertyChangeListener {

    static final int MEASURED_ROWS = 500; // rows, not pixels
    private static final int MIN_ELEMENT_WIDTH = 100;
    // A long name is cut at the start: it leaves room for the metrics, but the part after its packages shows whole up to
    // the second width
    private static final int MAX_ELEMENT_WIDTH = 320;
    private static final int MAX_OWN_NAME_WIDTH = 400;
    private static final int ELEMENT_PADDING = 5;
    private static final int METRIC_WIDTH = 100;

    private final ResultsTable table;
    // every column of the model, by id
    private final Map<String, TableColumn> columns = new LinkedHashMap<>();
    private @Nullable MetricTableSpecification specification = null;
    // A layout of the table sets the width of every column: the widths are saved once, after it
    private boolean savePending = false;
    // The columns that a comparison made wider, by id
    private final Map<String, Widened> widened = new HashMap<>();

    /**
     * A column with room for both values of a comparison.
     *
     * @param usual the width it has without the comparison, which is the one to save
     */
    private record Widened(int usual, int now) {
    }

    TableColumnLayout(@NotNull ResultsTable table) {
        this.table = table;
        table.getColumnModel().addColumnModelListener(this);
    }

    /**
     * After the table created its columns from the model (all of them, in model order) and got its renderers.
     */
    void rebuilt(@NotNull MetricTableSpecification specification) {
        // The columns of a pending width change no longer exist
        savePending = false;
        this.specification = specification;
        columns.clear();
        final MetricTableModel model = model();
        final TableColumnModel columnModel = table.getColumnModel();
        for (int i = 0; i < columnModel.getColumnCount(); i++) {
            final TableColumn column = columnModel.getColumn(i);
            columns.put(model.getColumnId(column.getModelIndex()), column);
            column.removePropertyChangeListener(this);
            column.addPropertyChangeListener(this);
        }
        applyWidths();
    }

    private void scheduleSave() {
        if (specification == null || savePending) {
            return;
        }
        savePending = true;
        SwingUtilities.invokeLater(this::flushSave);
    }

    private void flushSave() {
        if (savePending) {
            savePending = false;
            save();
        }
    }

    private void save() {
        if (specification == null) {
            return;
        }
        final List<String> shown = shownIds();
        final List<Integer> shownWidths = new ArrayList<>(shown.size());
        for (String id : shown) {
            final int width = columns.get(id).getWidth();
            final Widened wide = widened.get(id);
            // the width of the comparison goes with it, unless the user chose another one meanwhile
            shownWidths.add(wide != null && wide.now() == width ? wide.usual() : width);
        }
        // The table has columns only for the metrics with values: what is saved about the others stays
        final MetricTableModel model = model();
        final float scale = JBUIScale.scale(1f);
        // The widths of the columns that are not shown are at the scale they were saved at; the layout is saved at the
        // current one
        final ColumnOrder.Layout layout = ColumnOrder.merge(specification.getColumnOrder(),
                widthsAt(scale), shown, shownWidths, model::isKnownColumn, JBUI.scale(METRIC_WIDTH));
        if (layout.order().equals(specification.getColumnOrder())
                && layout.widths().equals(specification.getColumnWidths())
                && scale == specification.getColumnWidthScale()) {
            // Nothing changed: the views of the profile already show it, and telling them would make them save again
            return;
        }
        specification.setColumns(layout.order(), layout.widths(), scale);
        MetricTableModel.publishLayoutChange(specification, model);
    }

    private List<String> shownIds() {
        final MetricTableModel model = model();
        final List<String> ids = new ArrayList<>(table.getColumnCount());
        for (int column = 0; column < table.getColumnCount(); column++) {
            ids.add(model.getColumnId(table.convertColumnIndexToModel(column)));
        }
        return ids;
    }

    /// The saved widths in pixels at `scale`. Widths saved without a scale (by 0.1.4 and earlier) are taken as pixels at
    /// that scale already, so they do not change the first time they are read.
    private List<Integer> widthsAt(float scale) {
        final List<Integer> widths = specification.getColumnWidths();
        final float savedScale = specification.getColumnWidthScale();
        if (savedScale <= 0f || savedScale == scale) {
            return widths;
        }
        final List<Integer> scaled = new ArrayList<>(widths.size());
        for (int width : widths) {
            scaled.add(Math.round(width * scale / savedScale));
        }
        return scaled;
    }

    private Map<String, Integer> savedWidths() {
        final List<String> order = specification.getColumnOrder();
        final List<Integer> widths = widthsAt(JBUIScale.scale(1f));
        final Map<String, Integer> byId = new HashMap<>();
        for (int i = 0; i < Math.min(order.size(), widths.size()); i++) {
            byId.put(order.get(i), widths.get(i));
        }
        return byId;
    }

    private void applyWidths() {
        final Map<String, Integer> saved = savedWidths();
        final MetricTableModel model = model();
        final int elementColumn = model.getElementColumn();
        final boolean elementWidthSaved = saved.containsKey(model.getColumnId(elementColumn));
        final int elementWidth = elementWidthSaved ? 0 : measuredElementWidth(model, elementColumn);
        widened.clear();
        for (Map.Entry<String, TableColumn> entry : columns.entrySet()) {
            final TableColumn column = entry.getValue();
            final boolean element = column.getModelIndex() == elementColumn;
            final Integer savedWidth = saved.get(entry.getKey());
            final int width = savedWidth != null ? savedWidth : element ? elementWidth : JBUI.scale(METRIC_WIDTH);
            final int needed = element || !model.hasSnapshot() ? 0 : table.comparisonWidth(column);
            if (needed > width) {
                widened.put(entry.getKey(), new Widened(width, needed));
            }
            column.setPreferredWidth(Math.max(width, needed));
        }
    }

    private int measuredElementWidth(MetricTableModel model, int elementColumn) {
        final Graphics graphics = table.getGraphics();
        try {
            final FontMetrics fontMetrics = table.getFontMetrics(table.getFont());
            final int rowCount = Math.min(model.getRowCount(), MEASURED_ROWS);
            int widest = JBUI.scale(MIN_ELEMENT_WIDTH);
            int widestOwn = 0;
            for (int row = 0; row < rowCount; row++) {
                final String key = (String) model.getValueAt(row, elementColumn);
                // The text the cell renders, as MetricCellRenderer shows it
                final String name = key == null ? null : model.getElementText(row, key);
                if (name != null && !name.isEmpty()) {
                    final Rectangle2D stringBounds = fontMetrics.getStringBounds(name, graphics);
                    final Icon icon = model.getElementIcon(row);
                    final int iconWidth = icon == null ? 0 : icon.getIconWidth();
                    widest = Math.max(widest, (int) stringBounds.getWidth() + iconWidth);
                    widestOwn = Math.max(widestOwn,
                            fontMetrics.stringWidth(LeftEllipsis.shortest(name)) + iconWidth);
                }
            }
            final int most = Math.max(JBUI.scale(MAX_ELEMENT_WIDTH), Math.min(JBUI.scale(MAX_OWN_NAME_WIDTH),
                    widestOwn + JBUI.scale(ELEMENT_PADDING)));
            return Math.min(most, widest + JBUI.scale(ELEMENT_PADDING));
        } finally {
            if (graphics != null) {
                graphics.dispose();
            }
        }
    }

    private MetricTableModel model() {
        return (MetricTableModel) table.getModel();
    }

    @Override
    public void columnMoved(TableColumnModelEvent e) {
        save();
    }

    @Override
    public void propertyChange(PropertyChangeEvent evt) {
        if ("width".equalsIgnoreCase(evt.getPropertyName())) {
            scheduleSave();
        }
    }

    @Override
    public void columnAdded(TableColumnModelEvent e) {
    }

    @Override
    public void columnRemoved(TableColumnModelEvent e) {
    }

    @Override
    public void columnMarginChanged(ChangeEvent e) {
    }

    @Override
    public void columnSelectionChanged(ListSelectionEvent e) {
    }
}
