package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.CustomizedDataContext;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.PlatformDataKeys;
import com.intellij.openapi.actionSystem.UiDataProvider;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.testFramework.TestActionEvent;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.run.MetricsRun;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.testutil.HotSpotFixture;

import javax.swing.*;
import java.awt.datatransfer.DataFlavor;
import java.util.Arrays;
import java.util.List;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/** Copy puts the selected rows in the clipboard, with the header row and the values as the table shows them */
public class CopyRowsTest extends MetricsDisplayTestCase {

    private ResultsTable classTable() {
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "A", 0.25);
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "B", 0.5);
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "C", 1.0);
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
        ResultsUpdates.waitForShown();
        return display.getTable(MetricLevel.CLASS);
    }

    private static List<String> lines(String text) {
        return Arrays.asList(text.split("\n"));
    }

    private static int elementColumn(ResultsTable table) {
        return table.convertColumnIndexToView(((MetricTableModel) table.getModel()).getElementColumn());
    }

    private static int valueColumn(ResultsTable table) {
        return elementColumn(table) == 0 ? 1 : 0;
    }

    private static void selectAll(JTable table) {
        table.setRowSelectionInterval(0, table.getRowCount() - 1);
    }

    public void testCopiesTheHeaderAndTheSelectedRowsWithTheShownValues() {
        english(() -> {
            final ResultsTable table = classTable();
            final int element = elementColumn(table);
            final int value = valueColumn(table);
            selectAll(table);
            final List<String> lines = lines(TableCopy.of(table).text());
            assertEquals(1 + table.getRowCount(), lines.size());
            final String[] header = lines.get(0).split("\t", -1);
            assertEquals(table.getColumnCount(), header.length);
            assertEquals(table.getColumnName(element), header[element]);
            assertEquals(ClassMetrics.PERCENT_METHODS_JAVADOCED.getAbbreviation(), header[value]);
            for (int row = 0; row < table.getRowCount(); row++) {
                final String[] cells = lines.get(row + 1).split("\t", -1);
                assertEquals(table.getColumnCount(), cells.length);
                final String name = (String) table.getValueAt(row, element);
                assertEquals(name, cells[element]);
                assertEquals(switch (name) {
                    case "A" -> "25.00%";
                    case "B" -> "50.00%";
                    default -> "100.00%";
                }, cells[value]);
            }
        });
    }

    public void testCopiesAPercentageInSpanishWithoutTheNoBreakSpaceOfTheTable() {
        spanish(() -> {
            final ResultsTable table = classTable();
            final int value = valueColumn(table);
            selectAll(table);
            assertTrue(table.cellText(0, value), table.cellText(0, value).endsWith("\u00A0%"));
            final TableCopy copy = TableCopy.of(table);
            assertTrue(copy.text(), copy.text().contains("25,00%"));
            assertFalse(copy.text(), copy.text().contains("\u00A0"));
            assertFalse(copy.html(), copy.html().contains("\u00A0"));
        });
    }

    public void testCopiesOnlyTheSelectedRowsInTheOrderOfTheTable() {
        final ResultsTable table = classTable();
        final int element = elementColumn(table);
        table.setRowSelectionInterval(2, 2);
        table.addRowSelectionInterval(0, 0);
        final List<String> lines = lines(TableCopy.of(table).text());
        assertEquals(3, lines.size());
        assertEquals(table.getValueAt(0, element), lines.get(1).split("\t")[element]);
        assertEquals(table.getValueAt(2, element), lines.get(2).split("\t")[element]);
    }

    public void testCopiesTheColumnsInTheirVisibleOrderAndLeavesOutTheHiddenOnes() {
        english(() -> {
            final ResultsTable table = classTable();
            table.moveColumn(valueColumn(table), 0);
            selectAll(table);
            List<String> lines = lines(TableCopy.of(table).text());
            assertEquals(ClassMetrics.PERCENT_METHODS_JAVADOCED.getAbbreviation(), lines.get(0).split("\t")[0]);
            assertTrue(lines.get(1).split("\t")[0].endsWith("%"));

            table.removeColumn(table.getColumnModel().getColumn(0));
            lines = lines(TableCopy.of(table).text());
            assertFalse(Arrays.asList(lines.get(0).split("\t")).contains(ClassMetrics.PERCENT_METHODS_JAVADOCED.getAbbreviation()));
            assertEquals(table.getColumnCount(), lines.get(0).split("\t").length);
        });
    }

    public void testAlsoOffersAnHtmlTable() throws Exception {
        final ResultsTable table = classTable();
        table.setRowSelectionInterval(0, 0);
        final TableCopy copy = TableCopy.of(table);
        assertTrue(copy.isDataFlavorSupported(DataFlavor.allHtmlFlavor));
        assertTrue(copy.isDataFlavorSupported(DataFlavor.stringFlavor));
        final String html = (String) copy.getTransferData(DataFlavor.allHtmlFlavor);
        assertTrue(html, html.contains("<table>") && html.contains("<th>") && html.contains("<td>"));
        assertEquals(copy.text(), copy.getTransferData(DataFlavor.stringFlavor));
    }

    public void testTextOfACellKeepsTheColumnsAndRows() {
        final String text = TableCopy.text(new String[]{"a", "b"},
                List.<String[]>of(new String[]{"x\ty", "1\n2"}, new String[]{"", "3"}));
        assertEquals("a\tb\nx y\t1 2\n\t3\n", text);
    }

    public void testHtmlEscapesTheCells() {
        final String html = TableCopy.html(new String[]{"a<b"}, List.<String[]>of(new String[]{"x & y"}));
        assertTrue(html, html.contains("<th>a&lt;b</th>") && html.contains("<td>x &amp; y</td>"));
    }

    public void testCopyActionPutsTheRowsInTheClipboard() {
        final ResultsTable table = classTable();
        table.setRowSelectionInterval(0, 1);
        final AnAction copy = CopyAction.create(table);
        copy.actionPerformed(TestActionEvent.createTestEvent(copy));
        assertEquals(TableCopy.of(table).text(), CopyPasteManager.getInstance().getContents(DataFlavor.stringFlavor));
    }

    public void testThePlatformCopyIsTheTables() {
        final ResultsTable table = classTable();
        final DataContext context = CustomizedDataContext.withSnapshot(DataContext.EMPTY_CONTEXT,
                sink -> sink.uiDataSnapshot((UiDataProvider) table));
        final var provider = context.getData(PlatformDataKeys.COPY_PROVIDER);
        assertNotNull(provider);
        table.clearSelection();
        assertFalse(provider.isCopyEnabled(context));
        table.setRowSelectionInterval(0, 0);
        assertTrue(provider.isCopyEnabled(context));
        provider.performCopy(context);
        assertEquals(TableCopy.of(table).text(), CopyPasteManager.getInstance().getContents(DataFlavor.stringFlavor));
    }

    public void testTheMenuTextIsInEnglishAndSpanish() {
        english(() -> assertEquals("Copy",
                CopyAction.create(classTable()).getTemplatePresentation().getText()));
        spanish(() -> assertEquals("Copiar",
                CopyAction.create(classTable()).getTemplatePresentation().getText()));
    }

    public void testCopiesTheRowsOfTheSummary() {
        english(() -> {
            final HotSpotTable table = new HotSpotTable((level, element) -> null, (level, element) -> true);
            table.show(HotSpotGroups.group(HotSpotFixture.nested(), HotSpotFixture.TYPES), false);
            final HotSpotTableModel model = (HotSpotTableModel) table.getModel();
            int row = 0;
            while (model.hotSpotAt(row) == null) {
                row++;
            }
            table.setRowSelectionInterval(row, row);
            final List<String> lines = lines(TableCopy.of(table).text());
            assertEquals(2, lines.size());
            final String[] header = lines.get(0).split("\t", -1);
            final String[] cells = lines.get(1).split("\t", -1);
            assertEquals(table.getColumnCount(), header.length);
            assertEquals(header.length, cells.length);
            assertEquals("Element", header[1]);
            assertEquals("Error", cells[0]);
            assertEquals(model.elementAt(row), cells[1]);
            assertEquals(HotSpotTexts.excess(model.hotSpotAt(row).mostExceeded()),
                    cells[3]);
        });
    }
}
