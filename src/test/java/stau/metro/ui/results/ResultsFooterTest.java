package stau.metro.ui.results;

import com.intellij.openapi.editor.colors.EditorColors;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.util.Pair;
import com.intellij.ui.ScrollPaneFactory;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.run.MetricsResult;
import stau.metro.settings.MetricTableSpecification;

import javax.swing.*;
import java.awt.Color;
import java.awt.Point;
import java.awt.event.MouseListener;

import static stau.metro.testutil.Languages.english;

public class ResultsFooterTest extends MetricsDisplayTestCase {

    private ResultsTable table;
    private ResultsFooter footer;
    private MetricTableModel model;

    // LOC of each element, as element, value, element, value…
    private static MetricsResult loc(Object... elementsAndValues) {
        final MetricsResult results = new MetricsResult();
        for (int i = 0; i < elementsAndValues.length; i += 2) {
            results.postValue(MethodMetrics.LINES_OF_CODE, (String) elementsAndValues[i],
                    ((Number) elementsAndValues[i + 1]).doubleValue());
        }
        return results;
    }

    // A table set up as MetricsDisplay does, with its footer
    private static ResultsTable newTable() {
        final ResultsTable table = new ResultsTable();
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        return table;
    }

    private static ResultsFooter footerOf(ResultsTable table) {
        final ResultsFooter footer = new ResultsFooter(table);
        table.setStructureListener(() -> {
            table.installRenderers();
            footer.refresh();
        });
        table.setRowsListener(footer::rowsChanged);
        return footer;
    }

    private void show(MetricsResult results) {
        table = newTable();
        footer = footerOf(table);
        model = new MetricTableModel(results, MetricLevel.METHOD, new MetricTableSpecification(), selectedProfile());
        table.setModel(model);
    }

    private int viewColumn(String id) {
        for (int column = 0; column < model.getColumnCount(); column++) {
            if (model.getColumnId(column).equals(id)) {
                return table.convertColumnIndexToView(column);
            }
        }
        throw new AssertionError("No column " + id);
    }

    private int e() {
        return table.convertColumnIndexToView(model.getElementColumn());
    }

    private int c() {
        return viewColumn("method.loc");
    }

    private static Color modified() {
        return EditorColorsManager.getInstance().getGlobalScheme().getColor(EditorColors.MODIFIED_LINES_COLOR);
    }

    public void testTheFooterHasRowsOnlyWithMoreThanOneElement() {
        final ResultsFooter before = new ResultsFooter(new ResultsTable());
        assertEquals(0, before.getRowCount());
        assertFalse(before.getPane().isVisible());

        show(loc());
        assertEquals(0, footer.getRowCount());
        assertFalse(footer.getPane().isVisible());
        model.setResults(loc("A.a()", 3));
        assertEquals(0, footer.getRowCount());
        assertFalse(footer.getPane().isVisible());

        model.setResults(loc("A.a()", 3, "A.b()", 5));
        assertEquals(2, footer.getRowCount());
        assertTrue(footer.getPane().isVisible());

        model.setResults(loc("A.a()", 3));
        assertEquals(0, footer.getRowCount());
        assertFalse(footer.getPane().isVisible());
    }

    // As when the IDE opens a tool window that was hidden while its theme changed: the look and feel is installed again
    // in the tables, which have no rows yet
    public void testTheRowsHaveTheirHeightWhenTheLookAndFeelIsInstalledBeforeTheResults() {
        show(loc("A.a()", 3, "A.b()", 5));
        final int height = table.getRowHeight();
        assertEquals(height, cellHeight(table));
        assertEquals(height, footer.getRowHeight());

        table = newTable();
        footer = footerOf(table);
        SwingUtilities.updateComponentTreeUI(table);
        table.setModel(new MetricTableModel(loc("A.a()", 3, "A.b()", 5), MetricLevel.METHOD,
                new MetricTableSpecification(), selectedProfile()));
        assertEquals(height, table.getRowHeight());
        assertEquals(height, footer.getRowHeight());
    }

    public void testTheRowsHaveTheirHeightWhenTheyComeAfterTheColumns() {
        show(loc("A.a()", 3, "A.b()", 5));
        final int height = table.getRowHeight();

        table = newTable();
        footer = footerOf(table);
        SwingUtilities.updateComponentTreeUI(table);
        model = new MetricTableModel(loc("A.a()", 3, "A.b()", 5), MetricLevel.METHOD, new MetricTableSpecification(),
                selectedProfile());
        model.setNameFilter("nothing");
        table.setModel(model);
        assertEquals(0, table.getRowCount());
        model.setNameFilter("");
        assertEquals(2, table.getRowCount());
        assertEquals(height, table.getRowHeight());
        assertEquals(height, footer.getRowHeight());
    }

    // What the first cell of the table asks for
    private static int cellHeight(ResultsTable table) {
        return table.getCellRenderer(0, 0)
                .getTableCellRendererComponent(table, table.getValueAt(0, 0), true, true, 0, 0)
                .getPreferredSize().height;
    }

    public void testTheFooterShowsTheTotalAndTheAverage() {
        english(() -> {
            show(loc("A.a()", 3, "A.b()", 5));
            final int e = e();
            final int c = c();
            assertEquals("Total", footer.getValueAt(ResultsFooter.TOTAL_ROW, e));
            assertEquals("Average", footer.getValueAt(ResultsFooter.AVERAGE_ROW, e));
            assertEquals(8.0, footer.getValueAt(ResultsFooter.TOTAL_ROW, c));
            assertEquals(4.0, footer.getValueAt(ResultsFooter.AVERAGE_ROW, c));
            assertEquals("Total bold bg=null", look(footer, 0, e));
            assertEquals("Average bg=null", look(footer, 1, e));
            assertEquals("8 bold bg=null", look(footer, 0, c));
            assertEquals("4.00 bg=null", look(footer, 1, c));
            assertNull(rendered(footer, 0, c).getIcon());
            assertNull(tooltip(footer, 0, c));
            assertNull(tooltip(footer, 0, e));
        });
    }

    public void testWithASnapshotTheFooterShowsPairs() {
        english(() -> {
            show(loc("A.a()", 3, "A.b()", 5));
            model.setSnapshotResults(loc("A.a()", 1, "A.b()", 2));
            final int c = c();
            assertEquals(Pair.create(8.0, 3.0), footer.getValueAt(0, c));
            assertEquals(Pair.create(4.0, 1.5), footer.getValueAt(1, c));
            assertEquals("8/3 bold bg=" + modified(), look(footer, 0, c));
            assertEquals("4.00/1.50 bg=" + modified(), look(footer, 1, c));
            assertEquals("Changed by +5 (+166.7%), value 8, in the snapshot 3", tooltip(footer, 0, c));
            assertEquals("Changed by +2.5 (+166.7%), value 4.00, in the snapshot 1.50", tooltip(footer, 1, c));
            assertEquals("Changed by +5 (+166.7%), value 8, in the snapshot 3",
                    rendered(footer, 0, c).getAccessibleContext().getAccessibleDescription());
        });
    }

    public void testARowOnlyInTheSnapshotCountsForTheFooter() {
        english(() -> {
            show(loc("A.a()", 3));
            assertEquals(0, footer.getRowCount());
            model.setSnapshotResults(loc("A.a()", 1, "A.gone()", 2));
            final int c = c();
            assertEquals(2, footer.getRowCount());
            assertEquals(Pair.create(3.0, 3.0), footer.getValueAt(0, c));
            assertEquals("3 bold bg=null", look(footer, 0, c));      // the same total: no colour
            assertNull(tooltip(footer, 0, c));                       // and nothing to tell
            assertEquals("3.00/1.50 bg=" + modified(), look(footer, 1, c));
        });
    }

    public void testAMetricThatIsNotASumHasNoTotal() {
        final MetricsResult results = new MetricsResult();
        results.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.a()", 5.0);
        results.postValue(MethodMetrics.NESTING_DEPTH, "A.a()", 1.0);
        results.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.b()", 9.0);
        results.postValue(MethodMetrics.NESTING_DEPTH, "A.b()", 2.0);
        show(results);
        final int cc = viewColumn("method.cc");
        final int nbd = viewColumn("method.nbd");

        assertEquals(14.0, footer.getValueAt(0, cc));
        assertEquals(7.0, footer.getValueAt(1, cc));
        assertNull(footer.getValueAt(0, nbd));
        assertNull(footer.getValueAt(1, nbd));
        assertEquals("", rendered(footer, 0, nbd).getCharSequence(false).toString());
    }

    public void testTheFooterSharesTheColumnsOfTheTable() {
        show(loc("A.a()", 3, "A.b()", 5));
        assertEquals(0, e());
        assertEquals(1, c());
        assertSame(table.getColumnModel(), footer.getColumnModel());
        assertNull(footer.getTableHeader());
        assertFalse(footer.getAutoCreateColumnsFromModel());
        assertEquals(JTable.AUTO_RESIZE_OFF, footer.getAutoResizeMode());
        assertTrue(footer.getParent() instanceof JViewport);

        table.getColumnModel().getColumn(0).setWidth(180);
        assertEquals(180, footer.getCellRect(0, 0, true).width);

        table.moveColumn(0, 1);
        assertEquals(8.0, footer.getValueAt(ResultsFooter.TOTAL_ROW, 0));
        assertEquals(180, footer.getCellRect(0, 1, true).width);

        model.setResults(loc("A.a()", 3, "A.b()", 5, "A.c()", 10));   // the table creates its columns again
        assertSame(table.getColumnModel(), footer.getColumnModel());
        assertEquals(table.getColumnCount(), footer.getColumnCount());
        assertEquals(18.0, footer.getValueAt(ResultsFooter.TOTAL_ROW, 1));
    }

    public void testLayingOutTheFooterLeavesTheSharedWidthsAlone() {
        show(loc("A.a()", 3, "A.b()", 5));
        for (int column = 0; column < 2; column++) {
            table.getColumnModel().getColumn(column).setPreferredWidth(120);
            table.getColumnModel().getColumn(column).setWidth(120);
        }
        footer.getPane().setSize(1000, 100);
        // validate() lays out nothing without a window
        footer.getPane().doLayout();
        footer.getParent().doLayout();
        footer.doLayout();
        assertEquals(120, table.getColumnModel().getColumn(0).getWidth());
        assertEquals(120, table.getColumnModel().getColumn(1).getWidth());
        assertEquals(240, footer.getWidth());
    }

    public void testTheFooterIsATableOfItsOwn() {
        show(loc("A.a()", 3, "A.b()", 5));
        final JTable asTable = footer;
        assertFalse(asTable instanceof NavigatableTable);
        assertFalse(asTable instanceof com.intellij.openapi.actionSystem.UiDataProvider);
        for (MouseListener listener : footer.getMouseListeners()) {
            assertFalse(listener instanceof MetricTableMouseListener);
        }
        assertTrue(footer.isFocusable());
        assertTrue(footer.getRowSelectionAllowed());

        table.setRowSelectionInterval(1, 1);
        footer.setRowSelectionInterval(0, 0);
        assertEquals(1, table.getSelectedRowCount());
        assertEquals(1, table.getSelectedRow());

        english(() -> assertEquals("Total and average", footer.getAccessibleContext().getAccessibleName()));
        assertEquals(table.getRowHeight(), footer.getRowHeight());
    }

    // The table in its scroll pane, as MetricsDisplay puts it, followed by the footer
    private JScrollPane followed() {
        show(loc("A.a()", 3, "A.b()", 5));
        final JScrollPane scrollPane = ScrollPaneFactory.createScrollPane(table, true);
        footer.follow(scrollPane);
        return scrollPane;
    }

    public void testTheFooterScrollsSidewaysWithTheTableAndBack() {
        final JScrollPane scrollPane = followed();
        final JViewport footerViewport = (JViewport) footer.getParent();
        table.setSize(table.getPreferredSize());   // a viewport moves no view without a size
        final int y = table.getHeight() / 2;          // nor beyond the height of the table

        scrollPane.getViewport().setViewPosition(new Point(40, y));
        assertEquals(new Point(40, 0), footerViewport.getViewPosition());      // sideways only

        footerViewport.setViewPosition(new Point(15, 0));                      // the keyboard in the footer
        assertEquals(new Point(15, y), scrollPane.getViewport().getViewPosition());
    }

    public void testTheFooterIsAsWideAsTheViewportOfTheTable() {
        final JScrollPane scrollPane = followed();

        scrollPane.setSize(400, 200);
        scrollPane.getViewport().setBounds(0, 20, 385, 180);     // a vertical scroll bar of 15 on the right
        assertEquals(0, footer.getPane().getInsets().left);
        assertEquals(15, footer.getPane().getInsets().right);

        scrollPane.getViewport().setBounds(0, 20, 400, 180);     // the bar goes, or overlays the table
        assertEquals(0, footer.getPane().getInsets().right);

        scrollPane.getViewport().setBounds(15, 20, 385, 180);    // right to left: the bar on the left
        assertEquals(15, footer.getPane().getInsets().left);
        assertEquals(0, footer.getPane().getInsets().right);
    }
}
