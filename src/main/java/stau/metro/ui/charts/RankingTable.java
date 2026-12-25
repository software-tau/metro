package stau.metro.ui.charts;

import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.ui.popup.Balloon;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.EmptyTexts;
import stau.metro.ui.HeaderAlignment;
import stau.metro.ui.LiteralText;
import stau.metro.ui.results.LeftEllipsis;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumnModel;
import java.awt.Component;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.function.Predicate;

/**
 * Read-only table of elements with a bar in its second column. A double click asks the results
 * table to select the element, and says so when it is no longer there.
 */
public final class RankingTable extends JBTable {

    private static final int BALLOON_FADEOUT_MS = 3000;
    private static final int HEADER_MARGIN = 8;

    private final List<RankingRow> rows;
    private final Predicate<String> navigator;

    public RankingTable(@NotNull @Nls String elementHeader, @NotNull List<String> textHeaders,
                        @NotNull List<RankingRow> rows, @NotNull Predicate<String> navigator) {
        super(new Model(elementHeader, textHeaders, rows));
        EmptyTexts.install(this);
        this.rows = rows;
        this.navigator = navigator;
        final double scale = rows.stream().mapToDouble(row -> Math.abs(row.bar())).max().orElse(0);
        final TableColumnModel columns = getColumnModel();
        columns.getColumn(0).setPreferredWidth(JBUI.scale(320));
        columns.getColumn(0).setCellRenderer(new NameCellRenderer());
        columns.getColumn(1).setPreferredWidth(JBUI.scale(160));
        columns.getColumn(1).setCellRenderer(new BarCellRenderer(scale));
        final DefaultTableCellRenderer numbers = new DefaultTableCellRenderer();
        numbers.setHorizontalAlignment(SwingConstants.RIGHT);
        HeaderAlignment.install(this, column -> column >= 2);
        for (int column = 2; column < columns.getColumnCount(); column++) {
            columns.getColumn(column).setCellRenderer(numbers);
            columns.getColumn(column).setPreferredWidth(Math.max(columns.getColumn(column).getPreferredWidth(),
                    headerWidth(column)));
        }
        setShowGrid(false);
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() != 2 || !SwingUtilities.isLeftMouseButton(e)) {
                    return;
                }
                final int row = rowAtPoint(e.getPoint());
                if (row >= 0) {
                    openOrSayMissing(row, new RelativePoint(e));
                }
            }
        });
        // Enter and F4 open the selected row, as in the results tables
        for (int keyCode : new int[]{KeyEvent.VK_ENTER, KeyEvent.VK_F4}) {
            registerKeyboardAction(event -> openSelectedRow(), KeyStroke.getKeyStroke(keyCode, 0), WHEN_FOCUSED);
        }
    }

    // The width that shows the header of a column whole
    private int headerWidth(int column) {
        return getTableHeader().getDefaultRenderer()
                .getTableCellRendererComponent(this, getColumnName(column), false, false, -1, column)
                .getPreferredSize().width + JBUI.scale(HEADER_MARGIN);
    }

    private void openSelectedRow() {
        final int row = getSelectedRow();
        if (row >= 0) {
            final Rectangle bounds = getCellRect(row, 0, true);
            openOrSayMissing(row, new RelativePoint(this, new Point(bounds.x + bounds.width / 2, bounds.y)));
        }
    }

    private void openOrSayMissing(int viewRow, RelativePoint where) {
        if (!open(viewRow)) {
            sayMissing(where);
        }
    }

    /**
     * Shows the balloon that says an element is no longer in the results table
     */
    static void sayMissing(@NotNull RelativePoint where) {
        sayMissing(where, "charts.navigate.missing");
    }

    /**
     * Shows the balloon that says something about an element is no longer where it was asked for
     *
     * @param key the text of the bundle
     */
    static void sayMissing(@NotNull RelativePoint where, @NotNull @NonNls String key) {
        JBPopupFactory.getInstance()
                .createHtmlTextBalloonBuilder(MetroBundle.message(key),
                        MessageType.WARNING, null)
                .setFadeoutTime(BALLOON_FADEOUT_MS)
                .createBalloon()
                .show(where, Balloon.Position.above);
    }

    // A long name is cut at the start, where the names are alike, as in the results tables; the whole one is in the
    // tooltip and in the accessible name
    private static final class NameCellRenderer extends DefaultTableCellRenderer {

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            final String name = String.valueOf(value);
            final Insets insets = getInsets();
            final int width = table.getColumnModel().getColumn(column).getWidth()
                    - table.getColumnModel().getColumnMargin() - insets.left - insets.right;
            setText(LeftEllipsis.fit(name, width, getFontMetrics(getFont())::stringWidth));
            getAccessibleContext().setAccessibleName(name);
            return this;
        }
    }

    // The whole name of the element. The colour of the bar says its zone; the tooltip says it in words
    @Override
    public String getToolTipText(@NotNull MouseEvent event) {
        final int row = rowAtPoint(event.getPoint());
        final int column = columnAtPoint(event.getPoint());
        return row < 0 || column < 0 ? null : toolTipAt(row, column);
    }

    @Nullable String toolTipAt(int viewRow, int viewColumn) {
        final RankingRow row = rows.get(convertRowIndexToModel(viewRow));
        return switch (convertColumnIndexToModel(viewColumn)) {
            case 0 -> LiteralText.html(row.display());
            case 1 -> {
                final String zone = ChartTexts.zone(row.zone());
                yield zone.isEmpty() ? null : zone;
            }
            default -> null;
        };
    }

    /**
     * Asks the results table to select the element of a row.
     *
     * @return false if the results table no longer has it
     */
    boolean open(int viewRow) {
        return navigator.test(rows.get(convertRowIndexToModel(viewRow)).name());
    }

    private static final class Model extends AbstractTableModel {

        private final String elementHeader;
        private final List<String> textHeaders;
        private final List<RankingRow> rows;

        Model(String elementHeader, List<String> textHeaders, List<RankingRow> rows) {
            this.elementHeader = elementHeader;
            this.textHeaders = textHeaders;
            this.rows = rows;
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 2 + textHeaders.size();
        }

        @Override
        public String getColumnName(int column) {
            return column == 0 ? elementHeader : column == 1 ? "" : textHeaders.get(column - 2);
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            final RankingRow row = rows.get(rowIndex);
            return columnIndex == 0 ? row.display() : columnIndex == 1 ? row : row.texts().get(columnIndex - 2);
        }
    }
}
