package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.util.Pair;
import com.intellij.ui.ScrollPaneFactory;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.run.MetricsResult;
import stau.metro.settings.MetricTableSpecification;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.Point;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseListener;
import java.util.Arrays;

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
        show(results, MetricLevel.METHOD);
    }

    private void show(MetricsResult results, MetricLevel level) {
        table = newTable();
        footer = footerOf(table);
        model = new MetricTableModel(results, level, new MetricTableSpecification(), selectedProfile());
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
        assertTrue(height >= table.getFontMetrics(table.getFont()).getHeight());
        assertTrue("the severity icon", height >= AllIcons.General.Error.getIconHeight());
        assertEquals("the Summary too", height, new HotSpotTable((level, element) -> null, (level, element) -> false)
                .getRowHeight());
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
            footer.getColumnModel().getColumn(c).setWidth(200);     // room for both values
            assertEquals(Pair.create(8.0, 3.0), footer.getValueAt(0, c));
            assertEquals(Pair.create(4.0, 1.5), footer.getValueAt(1, c));
            assertEquals("3 → 8", rendered(footer, 0, c).toString());
            assertEquals("1.50 ↗ 4.00", rendered(footer, 1, c).toString());
            assertEquals("Changed by +5 (+166.7%): now 8, before 3", tooltip(footer, 0, c));
            assertEquals("Worse by +2.5 (+166.7%): now 4.00, before 1.50", tooltip(footer, 1, c));
            assertEquals("Changed by +5 (+166.7%): now 8, before 3",
                    rendered(footer, 0, c).getAccessibleContext().getAccessibleDescription());
        });
    }

    public void testARowOnlyInTheSnapshotCountsForTheFooter() {
        english(() -> {
            show(loc("A.a()", 3));
            assertEquals(0, footer.getRowCount());
            model.setSnapshotResults(loc("A.a()", 1, "A.gone()", 2));
            final int c = c();
            footer.getColumnModel().getColumn(c).setWidth(200);     // room for both values
            assertEquals(2, footer.getRowCount());
            assertEquals(Pair.create(3.0, 3.0), footer.getValueAt(0, c));
            assertEquals("3 bold bg=null", look(footer, 0, c));      // the same total: no colour
            assertNull(tooltip(footer, 0, c));                       // and nothing to tell
            assertEquals("1.50 ↗ 3.00", rendered(footer, 1, c).toString());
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

    // Its rows count the same code once for each package it is in: blank, beside the total of the metric that is not
    // recursive, and in a comparison too
    public void testARecursiveMetricHasNoTotalNorAverage() {
        final MetricsResult results = new MetricsResult();
        results.postValue(PackageMetrics.LINES_OF_CODE, "com.acme.app", 60.0);
        results.postValue(PackageMetrics.LINES_OF_CODE, "com.acme.lib", 40.0);
        results.postValue(PackageMetrics.LINES_OF_CODE_RECURSIVE, "com.acme", 100.0);
        results.postValue(PackageMetrics.LINES_OF_CODE_RECURSIVE, "com.acme.app", 60.0);
        results.postValue(PackageMetrics.LINES_OF_CODE_RECURSIVE, "com.acme.lib", 40.0);
        final MetricsResult previous = new MetricsResult();
        previous.postValue(PackageMetrics.LINES_OF_CODE, "com.acme.app", 50.0);
        previous.postValue(PackageMetrics.LINES_OF_CODE_RECURSIVE, "com.acme", 50.0);
        previous.postValue(PackageMetrics.LINES_OF_CODE_RECURSIVE, "com.acme.app", 50.0);
        show(results, MetricLevel.PACKAGE);

        english(() -> {
            assertEquals(100.0, footer.getValueAt(0, viewColumn("package.loc")));
            assertEquals(50.0, footer.getValueAt(1, viewColumn("package.loc")));
            assertNull(footer.getValueAt(0, viewColumn("package-recursive.loc")));
            assertNull(footer.getValueAt(1, viewColumn("package-recursive.loc")));

            model.setSnapshotResults(previous);
            assertEquals("50 → 100", rendered(footer, 0, viewColumn("package.loc")).toString());
            for (int row : new int[]{ResultsFooter.TOTAL_ROW, ResultsFooter.AVERAGE_ROW}) {
                final int recursive = viewColumn("package-recursive.loc");
                assertEquals("", rendered(footer, row, recursive).getCharSequence(false).toString());
                assertNull(tooltip(footer, row, recursive));
            }
        });
    }

    // The average of each class, as class, value, class, value…
    private static MetricsResult averages(Object... classesAndValues) {
        final Metric metric = ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY;
        final MetricsResult results = new MetricsResult();
        for (int i = 0; i < classesAndValues.length; i += 2) {
            results.postValue(metric, (String) classesAndValues[i], (Double) classesAndValues[i + 1]);
        }
        return results;
    }

    private void assertTheAverageDidNotChange(MetricsResult snapshot) {
        english(() -> {
            model.setSnapshotResults(snapshot);
            final int average = viewColumn(ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY.getId());
            assertEquals("0.20 bg=null", look(footer, ResultsFooter.AVERAGE_ROW, average));
            assertNull(tooltip(footer, ResultsFooter.AVERAGE_ROW, average));
        });
    }

    // The same values are the same average, whatever the order each side got them in: 0.3 + 0.2 + 0.1 is not
    // 0.1 + 0.2 + 0.3 in the last bit
    public void testTheAverageOfTheSameValuesDidNotChange() {
        show(averages("C", 0.3, "B", 0.2, "A", 0.1), MetricLevel.CLASS);
        assertTheAverageDidNotChange(averages("A", 0.1, "B", 0.2, "C", 0.3));
    }

    // Neither did it when a class was renamed, which puts its value at another place among the others
    public void testTheAverageDidNotChangeWithARenamedClass() {
        show(averages("A", 0.1, "B", 0.2, "C", 0.3), MetricLevel.CLASS);
        assertTheAverageDidNotChange(averages("B", 0.2, "C", 0.3, "D", 0.1));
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

    // The worst rows matter more than the totals, and to and fro the footer does not flicker
    public void testTheFooterGoesInAShortWindow() {
        show(loc("A.a()", 3, "A.b()", 5, "A.c()", 6, "A.d()", 7));
        final JScrollPane above = ScrollPaneFactory.createScrollPane(table, true);
        footer.follow(above);
        final JPanel tab = new JPanel(new BorderLayout());
        tab.add(above, BorderLayout.CENTER);
        tab.add(footer.getPane(), BorderLayout.SOUTH);
        final int least = table.getTableHeader().getPreferredSize().height + footer.getPane().getPreferredSize().height
                + 5 * table.getRowHeight();
        for (final int height : new int[]{least, least - 1, least + 200, least - 50, least}) {
            for (int i = 0; i < 2; i++) {
                tab.setSize(600, height);
                tab.doLayout();
                Arrays.stream(above.getComponentListeners()).forEach(listener -> listener.componentResized(
                        new ComponentEvent(above, ComponentEvent.COMPONENT_RESIZED)));
                assertEquals(height + " of " + least, height >= least, footer.getPane().isVisible());
            }
        }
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
