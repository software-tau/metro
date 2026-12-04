package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.ui.SearchTextField;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.settings.MetricTableSpecification;

import javax.swing.*;
import javax.swing.table.TableColumn;
import java.util.ArrayList;
import java.util.List;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// The filter by name, the column selector and Reset Layout of the tables of the results.
public class ResultsFilterAndColumnsTest extends MetricsDisplayTestCase {

    private static final String LOC = "method.loc";
    private static final String CC = "method.cc";

    private MetricsDisplay display;
    private MetricDisplaySpecification specification;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        display = new MetricsDisplay(getProject());
        specification = new MetricDisplaySpecification();
    }

    private static MetricsRun methods() {
        final MetricsRun run = new MetricsRun();
        final MetricsResult results = run.getResults(MetricLevel.METHOD);
        results.postValue(MethodMetrics.LINES_OF_CODE, "A.parseOrder()", 10.0);
        results.postValue(MethodMetrics.LINES_OF_CODE, "A.parseCustomer()", 20.0);
        results.postValue(MethodMetrics.LINES_OF_CODE, "B.render()", 30.0);
        results.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.parseOrder()", 2.0);
        results.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.parseCustomer()", 4.0);
        results.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "B.render()", 6.0);
        return run;
    }

    private void show(MetricsRun run) {
        display.setMetricsResults(specification, run, selectedProfile());
        ResultsUpdates.waitForShown();
    }

    private MetricTableModel model() {
        return (MetricTableModel) display.getTable(MetricLevel.METHOD).getModel();
    }

    private MetricTableSpecification saved() {
        return specification.getSpecification(MetricLevel.METHOD);
    }

    private void type(String text) {
        display.getFilterField(MetricLevel.METHOD).setText(text);
    }

    private List<String> rows() {
        final MetricTableModel model = model();
        final List<String> rows = new ArrayList<>();
        for (int row = 0; row < model.getRowCount(); row++) {
            rows.add((String) model.getValueAt(row, model.getElementColumn()));
        }
        return rows;
    }

    private List<String> shownColumns() {
        final JTable table = display.getTable(MetricLevel.METHOD);
        final List<String> ids = new ArrayList<>();
        for (int column = 0; column < table.getColumnCount(); column++) {
            ids.add(model().getColumnId(table.convertColumnIndexToModel(column)));
        }
        return ids;
    }

    private DefaultActionGroup menu(int viewColumn) {
        return ColumnMenu.create(getProject(), display.getTable(MetricLevel.METHOD), viewColumn);
    }

    private static void run(DefaultActionGroup menu, String text) {
        for (AnAction item : menu.getChildActionsOrStubs()) {
            if (text.equals(item.getTemplatePresentation().getText())) {
                item.actionPerformed(TestActionEvent.createTestEvent(item));
                return;
            }
        }
        throw new AssertionError("No item " + text);
    }

    // The column of the model that has the id
    private int indexOf(String id) {
        final MetricTableModel model = model();
        for (int column = 0; column < model.getColumnCount(); column++) {
            if (model.getColumnId(column).equals(id)) {
                return column;
            }
        }
        throw new AssertionError("No column " + id);
    }

    private int viewColumnOf(String id) {
        return display.getTable(MetricLevel.METHOD).convertColumnIndexToView(indexOf(id));
    }

    // The filter

    public void testTheTextKeepsTheRowsWithANameThatContainsItInAnyCase() {
        show(methods());
        assertEquals(3, rows().size());

        type("parse");
        assertEquals(2, rows().size());
        assertTrue(rows().toString(), rows().containsAll(List.of("A.parseOrder()", "A.parseCustomer()")));

        type("PARSEO");
        assertEquals(List.of("A.parseOrder()"), rows());

        type("zzz");
        assertEquals(List.of(), rows());

        type("");
        assertEquals(3, rows().size());
    }

    public void testTheTextMatchesTheInitialsOfTheHumpsOfAName() {
        show(methods());

        type("po");

        assertEquals(List.of("A.parseOrder()"), rows());
    }

    public void testTheFilterKeepsTheOrderOfTheRows() {
        show(methods());
        final MetricTableModel model = model();
        model.changeSort(indexOf(LOC), false);
        assertEquals(List.of("B.render()", "A.parseCustomer()", "A.parseOrder()"), rows());

        type("a.");

        assertEquals(List.of("A.parseCustomer()", "A.parseOrder()"), rows());
        model.changeSort(indexOf(LOC), true);
        assertEquals(List.of("A.parseOrder()", "A.parseCustomer()"), rows());
        type("");
        assertEquals(List.of("A.parseOrder()", "A.parseCustomer()", "B.render()"), rows());
    }

    public void testTheTotalAndTheAverageAreThoseOfTheWholeRun() {
        show(methods());
        final ResultsFooter footer = display.getFooter(MetricLevel.METHOD);
        final int loc = indexOf(LOC);
        assertEquals(2, footer.getRowCount());
        assertEquals(60.0, model().getSummaryValueAt(loc, true));

        type("render");

        assertEquals(List.of("B.render()"), rows());
        assertEquals(2, footer.getRowCount());
        assertTrue(footer.getPane().isVisible());
        assertEquals(60.0, model().getSummaryValueAt(loc, true));
        assertEquals(20.0, model().getSummaryValueAt(loc, false));

        type("zzz");
        assertEquals(0, footer.getRowCount());
    }

    public void testTheFilterCombinesWithTheOneOfWarnings() {
        display.setShowOnlyWarnings(true);
        display.setMetricsResults(specification, cyclomaticRun(23, 12, 4), selectedProfile());
        ResultsUpdates.waitForShown();
        assertEquals(List.of("A.error()", "A.warning()"), sorted(rows()));

        type("err");
        assertEquals(List.of("A.error()"), rows());

        type("ok");
        assertEquals(List.of(), rows());   // the row is there, but without a warning

        type("A.");
        assertEquals(List.of("A.error()", "A.warning()"), sorted(rows()));
        // The Total and the Average are those of the whole run, with the row that has no warning
        final int cc = indexOf(CC);
        assertEquals(39.0, model().getSummaryValueAt(cc, true));
    }

    private static List<String> sorted(List<String> values) {
        return values.stream().sorted().toList();
    }

    public void testTheTextStaysWhenTheResultsAreCalculatedAgain() {
        show(methods());
        type("parse");

        show(methods());

        assertEquals("parse", display.getFilterField(MetricLevel.METHOD).getText());
        assertEquals(2, rows().size());

        display.updateMetricsResults(methods());
        ResultsUpdates.waitForShown();
        assertEquals(2, rows().size());
    }

    // A tab with no rows is taken out of the results: one whose text matches nothing stays, with its field
    public void testATabWhoseFilterLeavesNoRowsStaysWhenTheResultsAreCalculatedAgain() {
        show(methods());
        type("zzz");
        assertEquals(List.of(), rows());

        show(methods());
        assertTrue(tabOf(display, MetricLevel.METHOD) >= 0);
        display.updateMetricsResults(methods());
        ResultsUpdates.waitForShown();
        assertTrue(tabOf(display, MetricLevel.METHOD) >= 0);
        display.updateMetricsResultsWithDiff(methods());
        ResultsUpdates.waitForShown();
        assertTrue(tabOf(display, MetricLevel.METHOD) >= 0);

        type("");
        assertEquals(3, rows().size());
    }

    // The Summary points at an element that the text of the filter leaves out: the text is cleared to show it
    public void testShowInTableFromTheSummaryClearsAFilterThatHidesTheElement() {
        display.setMetricsResults(specification, cyclomaticRun(23, 12, 4), selectedProfile());
        ResultsUpdates.waitForShown();
        type("ok");
        assertEquals(List.of("A.ok()"), rows());

        assertTrue(display.getSummaryPanel().hotSpotTable().showInTable(0));

        assertEquals("", display.getFilterField(MetricLevel.METHOD).getText());
        assertEquals(3, rows().size());
        final JTable table = display.getTable(MetricLevel.METHOD);
        assertEquals("A.error()", table.getModel().getValueAt(table.getSelectedRow(), model().getElementColumn()));
    }

    public void testEachTabHasItsOwnFilter() {
        final MetricsRun run = methods();
        run.getResults(MetricLevel.CLASS).postValue(
                stau.metro.metrics.classes.ClassMetrics.PERCENT_METHODS_JAVADOCED, "A", 0.5);
        run.getResults(MetricLevel.CLASS).postValue(
                stau.metro.metrics.classes.ClassMetrics.PERCENT_METHODS_JAVADOCED, "B", 0.5);
        show(run);

        type("parse");

        assertEquals(2, rows().size());
        assertEquals(2, display.getTable(MetricLevel.CLASS).getModel().getRowCount());
        final SearchTextField field = display.getFilterField(MetricLevel.CLASS);
        assertEquals("", field.getText());
        assertSame(field.getParent(), display.tabOf(MetricLevel.CLASS));
    }

    public void testTheFieldAsksForANameInTheLanguageOfThePlugin() {
        spanish(() -> {
            show(methods());
            assertEquals("Filtrar por nombre",
                    display.getFilterField(MetricLevel.METHOD).getTextEditor().getEmptyText().getText());
        });
        english(() -> {
            show(methods());
            assertEquals("Filter by name",
                    display.getFilterField(MetricLevel.METHOD).getTextEditor().getEmptyText().getText());
        });
    }

    // Hidden columns

    public void testAHiddenColumnIsNotShownAndTheOthersAre() {
        show(methods());
        assertTrue(shownColumns().containsAll(List.of(LOC, CC)));

        model().setColumnHidden(LOC, true);

        assertFalse(shownColumns().toString(), shownColumns().contains(LOC));
        assertTrue(shownColumns().contains(CC));
        assertEquals(List.of(LOC), saved().getHiddenColumns());
        // The footer shares the columns of the table
        assertEquals(display.getTable(MetricLevel.METHOD).getColumnCount(), display.getFooter(MetricLevel.METHOD)
                .getColumnCount());

        model().setColumnHidden(LOC, false);
        assertTrue(shownColumns().contains(LOC));
        assertEquals(List.of(), saved().getHiddenColumns());
    }

    public void testHiddenColumnsSurviveCalculatingAgain() {
        show(methods());
        model().setColumnHidden(LOC, true);

        show(methods());
        assertFalse(shownColumns().contains(LOC));

        display.updateMetricsResults(methods());
        ResultsUpdates.waitForShown();
        assertFalse(shownColumns().contains(LOC));
        assertTrue(shownColumns().contains(CC));
    }

    public void testTwoHiddenColumnsStayHiddenAfterCalculatingAgain() {
        final MetricsRun run = methods();
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.NESTING_DEPTH, "A.parseOrder()", 1.0);
        show(run);
        model().setColumnHidden(LOC, true);
        model().setColumnHidden(CC, true);
        assertEquals(List.of("@element", "method.nbd"), shownColumns());

        show(run);

        assertEquals(List.of("@element", "method.nbd"), shownColumns());
    }

    public void testTheColumnsAreHiddenWithoutChangingTheProfileOrTheRun() {
        final MetricsRun run = methods();
        show(run);
        final MetricInstance before = selectedProfile().getMetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        assertNotNull(before);

        model().setColumnHidden(CC, true);

        assertSame(before, selectedProfile().getMetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY));
        assertEquals(6.0, run.getResults(MetricLevel.METHOD)
                .getValueForMetric(MethodMetrics.CYCLOMATIC_COMPLEXITY, "B.render()"));
        // The thresholds dialog and the selector still list it
        assertTrue(java.util.Arrays.stream(model().getMetricInstances())
                .anyMatch(instance -> instance.getMetric().equals(MethodMetrics.CYCLOMATIC_COMPLEXITY)));
    }

    public void testTheElementColumnCannotBeHidden() {
        show(methods());

        model().setColumnHidden("@element", true);

        assertEquals(List.of(), saved().getHiddenColumns());
        assertTrue(shownColumns().contains("@element"));
    }

    public void testHidingTheSortColumnGoesBackToTheDefaultOrderAndShowingItSortsAgain() {
        show(methods());
        model().changeSort(indexOf(LOC), true);
        assertEquals(List.of("A.parseOrder()", "A.parseCustomer()", "B.render()"), rows());

        model().setColumnHidden(LOC, true);
        assertEquals(MetricTableModel.NO_SORT_COLUMN, model().getSortColumn());

        model().setColumnHidden(LOC, false);
        assertEquals(indexOf(LOC), model().getSortColumn());
        assertEquals(List.of("A.parseOrder()", "A.parseCustomer()", "B.render()"), rows());
    }

    public void testHidingASortColumnBeforeCalculatingAgainSortsByTheDefaultOrder() {
        show(methods());
        model().changeSort(indexOf(LOC), false);
        model().setColumnHidden(LOC, true);

        show(methods());

        assertEquals(MetricTableModel.NO_SORT_COLUMN, model().getSortColumn());
        assertEquals(LOC, saved().getSortColumnId());   // what is saved about the sort is not forgotten
    }

    public void testTheLayoutThatIsSavedKeepsTheHiddenColumnsPlaceAndWidth() {
        show(methods());
        final JTable table = display.getTable(MetricLevel.METHOD);
        table.getColumnModel().getColumn(viewColumnOf(LOC)).setWidth(88);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        assertEquals(88, (int) saved().getColumnWidths().get(saved().getColumnOrder().indexOf(LOC)));

        model().setColumnHidden(LOC, true);
        table.getColumnModel().getColumn(viewColumnOf(CC)).setWidth(137);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();

        assertTrue(saved().getColumnOrder().toString(), saved().getColumnOrder().containsAll(List.of(LOC, CC)));
        assertEquals(88, (int) saved().getColumnWidths().get(saved().getColumnOrder().indexOf(LOC)));
        assertEquals(137, (int) saved().getColumnWidths().get(saved().getColumnOrder().indexOf(CC)));
        assertEquals(List.of(LOC), saved().getHiddenColumns());

        // Shown again, the column has the width it had
        model().setColumnHidden(LOC, false);
        assertEquals(88, table.getColumnModel().getColumn(viewColumnOf(LOC)).getPreferredWidth());
    }

    public void testHideColumnOfTheMenuHidesTheColumnOfTheMenu() {
        show(methods());
        final JTable table = display.getTable(MetricLevel.METHOD);
        final int view = viewColumnOf(CC);
        table.setColumnSelectionInterval(view, view);

        run(menu(view), "Hide Column");

        assertFalse(shownColumns().contains(CC));
        assertTrue(shownColumns().contains(LOC));
        assertEquals(List.of(CC), saved().getHiddenColumns());
    }

    public void testTheColumnsSubmenuListsEveryMetricAndChecksTheShownOnes() {
        show(methods());
        model().setColumnHidden(CC, true);
        final DefaultActionGroup menu = menu(0);
        DefaultActionGroup columns = null;
        for (AnAction item : menu.getChildActionsOrStubs()) {
            if ("Columns".equals(item.getTemplatePresentation().getText())) {
                columns = (DefaultActionGroup) item;
            }
        }
        assertNotNull(columns);
        assertTrue(columns.isPopup());

        final AnAction[] toggles = columns.getChildActionsOrStubs();
        assertEquals(2, toggles.length);
        int checked = 0;
        for (AnAction toggle : toggles) {
            final com.intellij.openapi.actionSystem.AnActionEvent event = TestActionEvent.createTestEvent(toggle);
            toggle.update(event);
            if (com.intellij.openapi.actionSystem.Toggleable.isSelected(event.getPresentation())) {
                checked++;
            }
        }
        assertEquals(1, checked);
        // A check box shows its column again
        for (AnAction toggle : toggles) {
            if (!com.intellij.openapi.actionSystem.Toggleable.isSelected(
                    updated(toggle).getPresentation())) {
                toggle.actionPerformed(TestActionEvent.createTestEvent(toggle));
            }
        }
        assertEquals(List.of(), saved().getHiddenColumns());
        assertTrue(shownColumns().contains(CC));
    }

    private static com.intellij.openapi.actionSystem.AnActionEvent updated(AnAction action) {
        final com.intellij.openapi.actionSystem.AnActionEvent event = TestActionEvent.createTestEvent(action);
        action.update(event);
        return event;
    }

    // Reset Layout

    public void testResetLayoutForgetsTheSortTheWidthsTheOrderAndTheHiddenColumns() {
        show(methods());
        final JTable table = display.getTable(MetricLevel.METHOD);
        // The columns in another order, wider, one hidden, and sorted
        table.getColumnModel().moveColumn(0, table.getColumnCount() - 1);
        table.getColumnModel().getColumn(0).setWidth(222);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        model().changeSort(indexOf(LOC), false);
        model().setColumnHidden(CC, true);
        assertFalse(saved().getColumnOrder().isEmpty());
        assertFalse(saved().getColumnWidths().isEmpty());
        final List<String> sortedRows = List.of("B.render()", "A.parseCustomer()", "A.parseOrder()");
        assertEquals(sortedRows, rows());

        run(menu(0), "Reset Layout");

        assertEquals(List.of(), saved().getColumnOrder());
        assertEquals(List.of(), saved().getColumnWidths());
        assertEquals(List.of(), saved().getHiddenColumns());
        assertNull(saved().getSortColumnId());
        assertTrue(saved().isAscending());
        assertEquals(MetricTableModel.NO_SORT_COLUMN, model().getSortColumn());
        assertTrue(shownColumns().toString(), shownColumns().contains(CC));
        assertEquals("@element", shownColumns().get(0));
        // Worst first, then by name: no limit is crossed here
        assertEquals(List.of("A.parseCustomer()", "A.parseOrder()", "B.render()"), rows());
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        assertEquals(List.of(), saved().getHiddenColumns());
    }

    public void testResetLayoutOfATabLeavesTheOtherTabsAndTheFilter() {
        final MetricsRun run = methods();
        run.getResults(MetricLevel.CLASS).postValue(
                stau.metro.metrics.classes.ClassMetrics.PERCENT_METHODS_JAVADOCED, "A", 0.5);
        show(run);
        final MetricTableSpecification classes = specification.getSpecification(MetricLevel.CLASS);
        classes.setColumnOrder(List.of("@element"));
        classes.setColumnWidths(List.of(333));
        model().setColumnHidden(LOC, true);
        type("parse");

        model().resetLayout();

        assertEquals(List.of(), saved().getHiddenColumns());
        assertEquals(List.of("@element"), classes.getColumnOrder());
        assertEquals(List.of(333), classes.getColumnWidths());
        assertEquals("parse", display.getFilterField(MetricLevel.METHOD).getText());
        assertEquals(2, rows().size());
    }

    public void testTheTextsOfTheMenuAreInSpanish() {
        show(methods());
        spanish(() -> {
            final List<String> texts = new ArrayList<>();
            for (AnAction item : menu(viewColumnOf(CC)).getChildActionsOrStubs()) {
                if (item.getTemplatePresentation().getText() != null) {
                    texts.add(item.getTemplatePresentation().getText());
                }
            }
            assertTrue(texts.toString(), texts.containsAll(List.of("Ocultar columna", "Columnas",
                    "Restablecer disposición")));
        });
    }

    public void testTheColumnsButtonIsAvailableOnlyOnALevelTab() {
        final MetricsView view = new MetricsView(getProject());
        final AnAction columns = new ColumnsAction(view);
        view.getMetricsDisplay().setMetricsResults(specification, methods(), selectedProfile());
        ResultsUpdates.waitForShown();

        view.getMetricsDisplay().getTabbedPane().setSelectedIndex(0);
        assertFalse(updated(columns).getPresentation().isEnabled());

        view.getMetricsDisplay().getTabbedPane().setSelectedComponent(view.getMetricsDisplay().tabOf(MetricLevel.METHOD));
        assertTrue(updated(columns).getPresentation().isEnabled());
    }
}
