package stau.metro.ui.results;

import com.intellij.ui.JBColor;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.LiteralText;

import javax.accessibility.AccessibleContext;
import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseEvent;

/// The Total and Average rows of a results table, shown under it so that they stay in view. It shares the
/// columns of the table (widths, order, renderers) and reads the model the table has at each moment.
///
/// It only reads: it does not sort or navigate, and its selection is its own.
final class ResultsFooter extends JBTable {

    static final int TOTAL_ROW = 0;
    static final int AVERAGE_ROW = 1;

    private final ResultsTable table;
    private final JPanel pane = new JPanel(new BorderLayout());
    private final Border line = JBUI.Borders.customLineTop(JBColor.border());
    // The gaps beside the footer, under what of the scroll pane of the table is not its viewport
    private int leftGap = 0;
    private int rightGap = 0;

    ResultsFooter(@NotNull ResultsTable table) {
        super(new FooterModel(table), table.getColumnModel());
        this.table = table;
        setTableHeader(null);
        // Inside its viewport the footer keeps the widths of the shared columns as they are
        setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        final JViewport viewport = new JViewport();
        viewport.setView(this);
        pane.add(viewport, BorderLayout.CENTER);
        pane.setBorder(line);
        pane.setVisible(false);
    }

    /**
     * @return the footer under its separator line: it goes below the scroll pane of the table and is visible only
     * while there are summary rows
     */
    @NotNull JComponent getPane() {
        return pane;
    }

    /**
     * Keeps the footer under the columns of the table of the scroll pane: scrolled sideways with it, in both
     * directions, and as wide as its viewport, whatever a vertical scroll bar takes
     */
    void follow(@NotNull JScrollPane tableScrollPane) {
        final JViewport tableViewport = tableScrollPane.getViewport();
        final JViewport footerViewport = (JViewport) getParent();
        tableViewport.addChangeListener(event -> {
            copySideways(tableViewport, footerViewport);
            fitTo(tableScrollPane);
        });
        footerViewport.addChangeListener(event -> copySideways(footerViewport, tableViewport));
        // Its width may change without a change of the viewport
        tableScrollPane.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                fitTo(tableScrollPane);
            }
        });
        fitTo(tableScrollPane);
    }

    // The horizontal position, keeping the vertical one of the target; nothing when they agree, which ends the echo
    private static void copySideways(JViewport from, JViewport to) {
        final int x = from.getViewPosition().x;
        final Point position = to.getViewPosition();
        if (position.x != x) {
            to.setViewPosition(new Point(x, position.y));
        }
    }

    // Real pixels, not scaled ones: they are measured from the scroll pane
    private void fitTo(JScrollPane tableScrollPane) {
        final JViewport viewport = tableScrollPane.getViewport();
        final int left = Math.max(0, viewport.getX());
        final int right = Math.max(0, tableScrollPane.getWidth() - viewport.getX() - viewport.getWidth());
        if (left != leftGap || right != rightGap) {
            leftGap = left;
            rightGap = right;
            pane.setBorder(BorderFactory.createCompoundBorder(line,
                    BorderFactory.createEmptyBorder(0, left, 0, right)));
            pane.revalidate();
        }
    }

    /** After the table got another model or its model changed: the rows, their height, whether it shows */
    void refresh() {
        ((FooterModel) getModel()).fireTableDataChanged();
        setRowHeight(table.getRowHeight());
        pane.setVisible(getRowCount() > 0);
    }

    /**
     * After the rows of the table changed and its columns did not: whether it shows, as a filter that leaves no rows
     * leaves no summary rows either, and the height of its rows, which the table may have worked out only now. The
     * model tells nothing, which would clear the selected column, shared with the table.
     */
    void rowsChanged() {
        final int height = table.getRowHeight();
        if (getRowHeight() != height) {
            setRowHeight(height);
        }
        final boolean shown = getRowCount() > 0;
        if (pane.isVisible() != shown) {
            resizeAndRepaint();
            pane.setVisible(shown);
        } else if (shown) {
            repaint();   // the names of the rows say whether a filter hides rows that they count
        }
    }

    // The viewport asks for the height of the two rows, not for that of a JBTable
    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return getPreferredSize();
    }

    @Override
    public @Nullable String getToolTipText(@NotNull MouseEvent event) {
        final Point point = event.getPoint();
        final String tooltip = cellTooltip(rowAtPoint(point), columnAtPoint(point));
        return tooltip != null ? LiteralText.html(tooltip) : super.getToolTipText(event);
    }

    /**
     * @return in plain text, the state of the cell in a comparison, as in the table; null for the element column and
     * for a cell without a change
     */
    @Nullable @Nls String cellTooltip(int row, int column) {
        if (row < 0 || column < 0 || !(table.getModel() instanceof MetricTableModel model)) {
            return null;
        }
        final int modelColumn = convertColumnIndexToModel(column);
        if (model.isElementColumn(modelColumn)) {
            return null;
        }
        return MetricCellRenderer.diffText(model.getMetricForColumn(modelColumn), getValueAt(row, column),
                row == TOTAL_ROW, row == AVERAGE_ROW);
    }

    // There is no header to announce it
    @Override
    public AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) {
            accessibleContext = new AccessibleJBTable() {
                @Override
                public String getAccessibleName() {
                    return MetroBundle.message("ui.table.footer.name");
                }
            };
        }
        return accessibleContext;
    }

    // Two rows, Total and Average, while the model of the table has them; none otherwise
    private static final class FooterModel extends AbstractTableModel implements MetricRows {

        private final ResultsTable table;

        FooterModel(ResultsTable table) {
            this.table = table;
        }

        private @Nullable MetricTableModel model() {
            return table.getModel() instanceof MetricTableModel model ? model : null;
        }

        @Override
        public int getRowCount() {
            final MetricTableModel model = model();
            return model != null && model.hasSummaryRows() ? 2 : 0;
        }

        @Override
        public int getColumnCount() {
            final MetricTableModel model = model();
            return model == null ? 0 : model.getColumnCount();
        }

        @Override
        public String getColumnName(int column) {
            final MetricTableModel model = model();
            return model == null ? super.getColumnName(column) : model.getColumnName(column);
        }

        @Override
        public @Nullable Object getValueAt(int row, int column) {
            final MetricTableModel model = model();
            if (model != null && model.isElementColumn(column)
                    && model.getElementRowCount() < model.getUnfilteredRowCount()) {
                // The rows in sight do not add up to them
                return MetroBundle.message(row == TOTAL_ROW ? "ui.table.row-total.all" : "ui.table.row-mean.all");
            }
            return model == null ? null : model.getSummaryValueAt(column, row == TOTAL_ROW);
        }

        @Override
        public boolean isTotalRow(int row) {
            return row == TOTAL_ROW;
        }

        @Override
        public boolean isAverageRow(int row) {
            return row == AVERAGE_ROW;
        }

        @Override
        public @Nullable Icon getElementIcon(int row) {
            return null;
        }

        @Override
        public String getElementText(int row, String value) {
            return value;
        }
    }
}
