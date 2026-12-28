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
    // The narrowest column of a metric, for its header to be easy to click and to read
    private static final int MIN_METRIC_WIDTH = 56;
    // The width that is saved for a metric column that is as wide as its values. It was the one every column started
    // with, so the layouts saved with it get the width of their values too
    private static final int AUTOMATIC_WIDTH = 100;

    private final ResultsTable table;
    // every column of the model, by id
    private final Map<String, TableColumn> columns = new LinkedHashMap<>();
    private @Nullable MetricTableSpecification specification = null;
    // A layout of the table sets the width of every column: the widths are saved once, after it
    private boolean savePending = false;
    // The columns with another width than the saved one, by id: those as wide as their values, and those that a comparison
    // made wider
    private final Map<String, Fitted> fitted = new HashMap<>();
    // The scale of the IDE and the font of the table that the widths of the columns are for: when they change, the
    // columns keep theirs until followLook
    private float widthsScale = JBUIScale.scale(1f);
    private @Nullable Font widthsFont = null;

    /**
     * A column as wide as its values.
     *
     * @param saved the width to save for it while the user does not choose another one
     */
    private record Fitted(int saved, int now) {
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

    /**
     * The scale or the font of the IDE may have changed: the columns take from the saved layout the widths for those of
     * now. With the same ones, as after a change of theme, every column stays as it is. Nothing is saved: the layout is
     * the same one.
     */
    void followLook() {
        if (specification == null || widthsScale == JBUIScale.scale(1f) && table.getFont().equals(widthsFont)) {
            return;
        }
        flushSave();   // a width that the user has just chosen, before it is replaced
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
            final Fitted fit = fitted.get(id);
            shownWidths.add(fit != null && fit.now() == width ? fit.saved() : width);
        }
        // The table has columns only for the metrics with values: what is saved about the others stays
        final MetricTableModel model = model();
        // The widths of the columns that are not shown are at the scale they were saved at; the layout is saved at that
        // of the columns shown
        final List<Integer> savedWidths = widthsAt(widthsScale);
        final ColumnOrder.Layout layout = ColumnOrder.merge(specification.getColumnOrder(),
                savedWidths, shown, shownWidths, model::isKnownColumn, automaticWidth());
        if (layout.order().equals(specification.getColumnOrder()) && layout.widths().equals(savedWidths)
                && specification.getColumnWidthScale() > 0f) {
            // Nothing changed, but perhaps the scale: the views of the profile already show it, and telling them would
            // make them save again
            return;
        }
        specification.setColumns(layout.order(), layout.widths(), widthsScale);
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
        final List<Integer> widths = widthsAt(widthsScale);
        final Map<String, Integer> byId = new HashMap<>();
        for (int i = 0; i < Math.min(order.size(), widths.size()); i++) {
            byId.put(order.get(i), widths.get(i));
        }
        return byId;
    }

    // AUTOMATIC_WIDTH at the scale of the widths of the columns
    private int automaticWidth() {
        return Math.round(AUTOMATIC_WIDTH * widthsScale);
    }

    private void applyWidths() {
        widthsScale = JBUIScale.scale(1f);
        widthsFont = table.getFont();
        final Map<String, Integer> saved = savedWidths();
        final MetricTableModel model = model();
        final int elementColumn = model.getElementColumn();
        final boolean elementWidthSaved = saved.containsKey(model.getColumnId(elementColumn));
        final int elementWidth = elementWidthSaved ? 0 : measuredElementWidth(model, elementColumn);
        fitted.clear();
        for (Map.Entry<String, TableColumn> entry : columns.entrySet()) {
            final TableColumn column = entry.getValue();
            final boolean element = column.getModelIndex() == elementColumn;
            if (element) {
                column.setPreferredWidth(saved.getOrDefault(entry.getKey(), elementWidth));
                continue;
            }
            final int savedWidth = saved.getOrDefault(entry.getKey(), automaticWidth());
            final int width = widthOf(column, savedWidth, model.hasSnapshot());
            if (width != savedWidth) {
                fitted.put(entry.getKey(), new Fitted(savedWidth, width));
            }
            column.setPreferredWidth(width);
        }
    }

    // That of its header and its values, unless the user chose one: a comparison only makes that one wider, as it says
    // little without both values
    private int widthOf(TableColumn column, int savedWidth, boolean comparison) {
        if (savedWidth != automaticWidth()) {
            return comparison ? Math.max(savedWidth, table.valuesWidth(column)) : savedWidth;
        }
        final int header = ((HeaderRenderer) column.getHeaderRenderer()).fullWidth(table, column);
        return Math.max(JBUI.scale(MIN_METRIC_WIDTH), Math.max(header, table.valuesWidth(column)));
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
