package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.TestActionEvent;
import stau.metro.core.MetricLevel;
import stau.metro.export.MarkdownTable;
import stau.metro.hotspots.Change;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.testutil.HotSpotFixture;
import stau.metro.testutil.Profiles;

import javax.swing.*;
import java.awt.Point;
import java.awt.datatransfer.DataFlavor;
import java.util.Arrays;
import java.util.List;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// Copy as Markdown puts the selected rows of a results table, or the hot spots of the Summary under its global line,
/// in the clipboard as a Markdown table that GitHub shows as the table does.
public class CopyAsMarkdownTest extends MetricsDisplayTestCase {

    private static final String ODD_NAME = "p.Box<T>.get(Map<K, V>|`x`)";

    private void withComplexityProfile(Runnable action) {
        Profiles.withSelected(Profiles.prebuilt("complexity"), action);
    }

    // v(G) of A.error() beyond the error threshold (20), of A.warning() beyond the warning one (10), of A.ok() within
    private ResultsTable methodTable(MetricsDisplay display, MetricsRun run) {
        display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
        ResultsUpdates.waitForShown();
        return display.getTable(MetricLevel.METHOD);
    }

    private ResultsTable methodTable() {
        return methodTable(new MetricsDisplay(getProject()), cyclomaticRun(23, 12, 4));
    }

    private static int elementColumn(JTable table) {
        return table.convertColumnIndexToView(((MetricTableModel) table.getModel()).getElementColumn());
    }

    private static int metricColumn(JTable table) {
        return elementColumn(table) == 0 ? 1 : 0;
    }

    private static List<String> lines(String text) {
        return Arrays.asList(text.split("\n"));
    }

    // The cells of a line of the table, which escapes no pipe in these tests
    private static List<String> cells(String line) {
        assertTrue(line, line.startsWith("| ") && line.endsWith(" |"));
        return Arrays.asList(line.substring(2, line.length() - 2).split(" \\| ", -1));
    }

    private static String valueOf(ResultsTable table, String markdown, String element) {
        for (String line : lines(markdown).subList(2, lines(markdown).size())) {
            final List<String> cells = cells(line);
            if (cells.get(elementColumn(table)).equals(element)) {
                return cells.get(metricColumn(table));
            }
        }
        throw new AssertionError("No row for " + element + " in\n" + markdown);
    }

    public void testCopiesTheSelectedRowsWithTheShownValuesAndMarksThoseBeyondAThreshold() {
        withComplexityProfile(() -> english(() -> {
            final ResultsTable table = methodTable();
            table.setRowSelectionInterval(0, table.getRowCount() - 1);
            final String markdown = TableMarkdown.selection(table);

            final List<String> lines = lines(markdown);
            assertEquals(2 + table.getRowCount(), lines.size());
            final List<String> header = cells(lines.get(0));
            assertEquals(table.getColumnCount(), header.size());
            assertEquals(table.getColumnName(elementColumn(table)), header.get(elementColumn(table)));
            assertEquals(MethodMetrics.CYCLOMATIC_COMPLEXITY.getAbbreviation(), header.get(metricColumn(table)));
            final List<String> alignments = cells(lines.get(1));
            assertEquals("---", alignments.get(elementColumn(table)));
            assertEquals("---:", alignments.get(metricColumn(table)));
            assertEquals("23 " + MarkdownTable.ERROR_MARK, valueOf(table, markdown, "A.error()"));
            assertEquals("12 " + MarkdownTable.WARNING_MARK, valueOf(table, markdown, "A.warning()"));
            assertEquals("4", valueOf(table, markdown, "A.ok()"));
        }));
    }

    public void testCopiesOnlyTheSelectedRowsInTheOrderOfTheTable() {
        final ResultsTable table = methodTable();
        table.setRowSelectionInterval(2, 2);
        table.addRowSelectionInterval(0, 0);
        final List<String> lines = lines(TableMarkdown.selection(table));
        assertEquals(4, lines.size());
        assertEquals(table.getValueAt(0, elementColumn(table)), cells(lines.get(2)).get(elementColumn(table)));
        assertEquals(table.getValueAt(2, elementColumn(table)), cells(lines.get(3)).get(elementColumn(table)));
    }

    public void testCopiesTheColumnsInTheirVisibleOrderAndLeavesOutTheHiddenOnes() {
        english(() -> {
            final ResultsTable table = methodTable(new MetricsDisplay(getProject()), methodRun());
            table.setRowSelectionInterval(0, 0);
            final int loc = viewColumnOf(table, MethodMetrics.LINES_OF_CODE.getAbbreviation());
            table.moveColumn(loc, 0);
            List<String> lines = lines(TableMarkdown.selection(table));
            assertEquals(MethodMetrics.LINES_OF_CODE.getAbbreviation(), cells(lines.get(0)).get(0));
            assertEquals("---:", cells(lines.get(1)).get(0));
            assertEquals("3", cells(lines.get(2)).get(0));

            // as Hide Column in the menu of the column does
            final MetricTableModel model = (MetricTableModel) table.getModel();
            model.setColumnHidden(model.getColumnId(table.convertColumnIndexToModel(0)), true);
            ResultsUpdates.waitForShown();
            table.setRowSelectionInterval(0, 0);
            lines = lines(TableMarkdown.selection(table));
            assertFalse(cells(lines.get(0)).contains(MethodMetrics.LINES_OF_CODE.getAbbreviation()));
            assertEquals(table.getColumnCount(), cells(lines.get(0)).size());
            assertEquals(table.getColumnCount(), cells(lines.get(2)).size());
        });
    }

    private static int viewColumnOf(JTable table, String name) {
        for (int column = 0; column < table.getColumnCount(); column++) {
            if (name.equals(table.getColumnName(column))) {
                return column;
            }
        }
        throw new AssertionError("No column " + name);
    }

    public void testEscapesTheMarkdownOfTheNames() {
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, ODD_NAME, 1.0);
        final ResultsTable table = methodTable(new MetricsDisplay(getProject()), run);
        table.setRowSelectionInterval(0, 0);
        final String markdown = TableMarkdown.selection(table);
        assertTrue(markdown, markdown.contains("| p.Box\\<T\\>.get(Map\\<K, V\\>\\|\\`x\\`) |"));
        assertEquals(3, lines(markdown).size());
    }

    // In a comparison the cell shows the current and the previous value, and the marker is of the current one
    public void testInAComparisonTheMarkerIsOfTheCurrentValue() {
        withComplexityProfile(() -> english(() -> {
            final MetricsDisplay display = new MetricsDisplay(getProject());
            methodTable(display, cyclomaticRun(23, 12, 4));
            final MetricsRun previous = new MetricsRun();
            final MetricsResult methods = previous.getResults(MetricLevel.METHOD);
            methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.error()", 5.0);
            methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.warning()", 12.0);
            methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.gone()", 30.0);
            display.overlayWithDiff(previous);
            ResultsUpdates.waitForShown();
            final ResultsTable table = display.getTable(MetricLevel.METHOD);
            table.setRowSelectionInterval(0, table.getRowCount() - 1);
            final String markdown = TableMarkdown.selection(table);

            assertEquals("5 → 23 " + MarkdownTable.ERROR_MARK, valueOf(table, markdown, "A.error()"));
            assertEquals("12 " + MarkdownTable.WARNING_MARK, valueOf(table, markdown, "A.warning()"));
            assertEquals("+4", valueOf(table, markdown, "A.ok()"));
            assertEquals("−30", valueOf(table, markdown, "A.gone()"));
        }));
    }

    // The values, the names of the columns and the severities follow the language of the plugin, as the table does
    public void testTheTextsAndNumbersFollowTheLanguageOfThePlugin() {
        spanish(() -> {
            final MetricsRun run = new MetricsRun();
            run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "A", 0.255);
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
            ResultsUpdates.waitForShown();
            final ResultsTable table = display.getTable(MetricLevel.CLASS);
            table.setRowSelectionInterval(0, 0);
            final List<String> lines = lines(TableMarkdown.selection(table));
            // for a person to read: with the no-break space of the table, which Copy leaves out (CopyRowsTest)
            final String value = cells(lines.get(2)).get(metricColumn(table));
            assertEquals("25,50\u00A0%", value);
            assertEquals(table.cellText(0, metricColumn(table)), value);
            assertEquals(table.getColumnName(elementColumn(table)), cells(lines.get(0)).get(elementColumn(table)));

            final SummaryPanel panel = summary();
            final HotSpotTable summary = panel.hotSpotTable();
            final int warning = rowOfElement(summary, ODD_NAME);
            summary.setRowSelectionInterval(warning, warning);
            final List<String> summaryLines = lines(TableMarkdown.selection(summary));
            assertEquals("Puntos calientes: 2 de 850 elementos · errores: 1", summaryLines.get(0));
            final int severity = summary.convertColumnIndexToView(HotSpotTableModel.SEVERITY_COLUMN);
            final int element = summary.convertColumnIndexToView(HotSpotTableModel.ELEMENT_COLUMN);
            assertEquals("Elemento", cells(summaryLines.get(2)).get(element));
            assertEquals(MarkdownTable.WARNING_MARK + " Aviso", cells(summaryLines.get(4)).get(severity));
        });
    }

    public void testTheActionCopiesTheSelectedRowsAndIsDisabledWithoutThem() {
        final ResultsTable table = methodTable();
        final AnAction copy = CopyAsMarkdownAction.selection(table);
        table.clearSelection();
        assertFalse(updated(copy).getPresentation().isEnabled());

        table.setRowSelectionInterval(0, 1);
        assertTrue(updated(copy).getPresentation().isEnabled());
        copy.actionPerformed(TestActionEvent.createTestEvent(copy));
        assertEquals(TableMarkdown.selection(table),
                CopyPasteManager.getInstance().getContents(DataFlavor.stringFlavor));
    }

    // It only reads what the table shows, as the Copy next to it
    public void testTheActionsWorkWhileIndexing() {
        final ResultsTable table = methodTable();
        table.setRowSelectionInterval(0, 0);
        final HotSpotTable hotSpots = summary().hotSpotTable();
        final DumbModeTestUtils.EternalTaskShutdownToken token =
                DumbModeTestUtils.startEternalDumbModeTask(getProject());
        try {
            assertTrue(DumbService.isDumb(getProject()));
            for (AnAction action : List.of(CopyAsMarkdownAction.selection(table), CopyAsMarkdownAction.all(hotSpots))) {
                assertTrue(action.isDumbAware());
                assertTrue(updated(action).getPresentation().isEnabled());
            }
        } finally {
            DumbModeTestUtils.endEternalDumbModeTaskAndWaitForSmartMode(getProject(), token);
        }
    }

    public void testTheMenuOfACellHasCopyAsMarkdownAfterCopy() {
        english(() -> {
            final ResultsTable table = methodTable();
            final AnAction[] items = new MetricTableMouseListener(getProject(), table)
                    .menu(0, metricColumn(table)).getChildActionsOrStubs();
            // after Jump to Source and a separator
            assertEquals("Copy", items[2].getTemplatePresentation().getText());
            assertEquals("Copy as Markdown", items[3].getTemplatePresentation().getText());
        });
    }

    public void testTheMenuTextsAreInEnglishAndSpanish() {
        final ResultsTable table = methodTable();
        final HotSpotTable hotSpots = summary().hotSpotTable();
        english(() -> {
            assertEquals("Copy as Markdown", CopyAsMarkdownAction.selection(table).getTemplatePresentation().getText());
            assertEquals("Copy All as Markdown",
                    CopyAsMarkdownAction.all(hotSpots).getTemplatePresentation().getText());
        });
        spanish(() -> {
            assertEquals("Copiar como Markdown",
                    CopyAsMarkdownAction.selection(table).getTemplatePresentation().getText());
            assertEquals("Copiar todo como Markdown",
                    CopyAsMarkdownAction.all(hotSpots).getTemplatePresentation().getText());
        });
    }

    private SummaryPanel summary() {
        final SummaryPanel panel = new SummaryPanel((level, element) -> null, (level, element) -> true);
        panel.show(new HotSpotReport(List.of(HotSpotFixture.method("A.big()", 30, Change.NONE),
                HotSpotFixture.method(ODD_NAME, 12, Change.NONE)), 850, true, false, 0));
        return panel;
    }

    private static AnAction item(AnAction[] items, String text) {
        return Arrays.stream(items).filter(item -> text.equals(item.getTemplatePresentation().getText()))
                .findFirst().orElseThrow(() -> new AssertionError("No item " + text));
    }

    public void testTheSummaryCopiesTheSelectedHotSpotUnderItsGlobalLine() {
        english(() -> {
            final SummaryPanel panel = summary();
            final HotSpotTable table = panel.hotSpotTable();
            final int big = rowOfElement(table, "A.big()");
            table.setRowSelectionInterval(big, big);
            perform(item(table.menu(big, new Point(0, 0)).getChildActionsOrStubs(), "Copy as Markdown"));
            final String markdown = CopyPasteManager.getInstance().getContents(DataFlavor.stringFlavor);

            final List<String> lines = lines(markdown);
            assertEquals(5, lines.size());
            assertEquals(panel.globalLineText(), lines.get(0));
            assertEquals("Hot spots: 2 of 850 elements · errors: 1", lines.get(0));
            assertEquals("", lines.get(1));
            final int severity = table.convertColumnIndexToView(HotSpotTableModel.SEVERITY_COLUMN);
            final int element = table.convertColumnIndexToView(HotSpotTableModel.ELEMENT_COLUMN);
            final int excess = table.convertColumnIndexToView(HotSpotTableModel.EXCESS_COLUMN);
            final int count = table.convertColumnIndexToView(HotSpotTableModel.COUNT_COLUMN);
            final List<String> header = cells(lines.get(2));
            assertEquals(table.getColumnCount(), header.size());
            assertEquals("", header.get(severity));
            assertEquals("Element", header.get(element));
            final List<String> alignments = cells(lines.get(3));
            assertEquals("---", alignments.get(element));
            assertEquals("---:", alignments.get(excess));
            assertEquals("---:", alignments.get(count));
            final List<String> row = cells(lines.get(4));
            assertEquals(MarkdownTable.ERROR_MARK + " Error", row.get(severity));
            assertEquals("A.big()", row.get(element));
            assertEquals(table.cellText(big, excess), row.get(excess));
        });
    }

    public void testTheSummaryCopiesEveryHotSpotItShowsWithCopyAll() {
        english(() -> {
            final SummaryPanel panel = summary();
            final HotSpotTable table = panel.hotSpotTable();
            table.setRowSelectionInterval(0, 0);
            final AnAction all = item(table.menu(0, new Point(0, 0)).getChildActionsOrStubs(),
                    "Copy All as Markdown");
            assertTrue(updated(all).getPresentation().isEnabled());
            perform(all);
            final String markdown = CopyPasteManager.getInstance().getContents(DataFlavor.stringFlavor);

            final List<String> lines = lines(markdown);
            assertEquals(4 + 2, lines.size());
            assertEquals(panel.globalLineText(), lines.get(0));
            assertTrue(markdown, markdown.contains(" p.Box\\<T\\>.get(Map\\<K, V\\>\\|\\`x\\`) "));
            assertTrue(markdown, markdown.contains("| " + MarkdownTable.WARNING_MARK + " Warning |"));
            assertEquals(markdown, table.allAsMarkdown());
        });
    }

    // Copy All copies what the Summary shows with every class expanded, in its order, without expanding any
    public void testCopyAllCopiesTheMethodsOfCollapsedClassesUnderTheirClass() {
        english(() -> {
            final SummaryPanel panel = new SummaryPanel((level, element) -> null, (level, element) -> true);
            panel.show(new HotSpotReport(HotSpotFixture.nested(), 850, true, false, 0), HotSpotFixture.TYPES);
            final HotSpotTable table = panel.hotSpotTable();
            final HotSpotTableModel model = (HotSpotTableModel) table.getModel();
            assertEquals(3, table.getRowCount());   // p.Util and p.Big collapsed, and p.KKt.top()
            final int element = table.convertColumnIndexToView(HotSpotTableModel.ELEMENT_COLUMN);
            final int severity = table.convertColumnIndexToView(HotSpotTableModel.SEVERITY_COLUMN);

            for (boolean sorted : new boolean[]{false, true}) {
                if (sorted) {
                    table.getRowSorter().toggleSortOrder(HotSpotTableModel.EXCESS_COLUMN);
                }
                final List<String> lines = lines(table.allAsMarkdown());
                final List<List<String>> rows = lines.subList(4, lines.size()).stream().map(CopyAsMarkdownTest::cells)
                        .toList();
                // the hot spots in the order of the Summary, and p.Util, which is no hot spot, before its methods
                final List<String> hotSpots = rows.stream().filter(row -> !row.get(severity).isEmpty())
                        .map(row -> row.get(element)).toList();
                assertEquals(model.hotSpotsInOrder().stream().map(HotSpot::element).toList(), hotSpots);
                assertEquals(7, rows.size());
                final List<String> elements = rows.stream().map(row -> row.get(element)).toList();
                assertEquals(elements.indexOf("p.Util") + 1,
                        Math.min(elements.indexOf("p.Util.parse()"), elements.indexOf("p.Util.format()")));
                assertTrue(elements.contains("p.Big.sign()") && elements.contains("p.Big.verify()"));
                assertEquals(3, table.getRowCount());
                assertTrue(model.expanded().isEmpty());
            }
        });
    }

    private static int rowOfElement(HotSpotTable table, String element) {
        final HotSpotTableModel model = (HotSpotTableModel) table.getModel();
        for (int row = 0; row < table.getRowCount(); row++) {
            if (element.equals(model.elementAt(row))) {
                return row;
            }
        }
        throw new AssertionError("No row for " + element);
    }

    private static AnActionEvent updated(AnAction action) {
        final AnActionEvent event = TestActionEvent.createTestEvent(action);
        action.update(event);
        return event;
    }

    private static void perform(AnAction action) {
        action.actionPerformed(TestActionEvent.createTestEvent(action));
    }
}
