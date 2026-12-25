package stau.metro.ui.results;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.ui.SearchTextField;
import com.intellij.util.Alarm;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.settings.MetricTableSpecification;
import stau.metro.settings.StauMetroConfig;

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

    // The footer

    public void testTheFooterFollowsTheRowsThatTheFilterLeaves() {
        show(methods());
        final JComponent footer = display.getFooter(MetricLevel.METHOD).getPane();
        assertTrue(footer.isVisible());

        type("zzz");
        assertFalse(footer.isVisible());
        type("");
        assertTrue(footer.isVisible());

        // An update while the filter leaves no row
        type("zzz");
        display.updateMetricsResults(methods());
        ResultsUpdates.waitForShown();
        assertFalse(footer.isVisible());
        type("");
        assertTrue(footer.isVisible());
    }

    public void testTheFooterThatComesAndGoesKeepsTheSelectedColumn() {
        show(methods());
        final JTable table = display.getTable(MetricLevel.METHOD);
        table.setColumnSelectionInterval(1, 1);

        type("zzz");
        type("");

        assertEquals(1, table.getSelectedColumn());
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

    // MTR-140: a large table filters its rows off the EDT, in the order they are in; meanwhile it shows those of before
    public void testALargeTableFiltersOffTheEdt() {
        show(largeMethodRun());
        model().changeSort(indexOf(LOC), false);
        ResultsUpdates.waitForShown();
        final List<String> before = rows();

        type("parser1");

        assertNotNull(display.getUpdatingLayer().getText());
        assertEquals(before, rows());
        assertEquals(before, display.shown().rows().get(MetricLevel.METHOD));   // what Only the Rows Shown exports
        ResultsUpdates.waitForShown();
        assertNull(display.getUpdatingLayer().getText());
        final List<String> filtered = before.stream().filter(NameFilter.of("parser1")).toList();
        assertTrue(filtered.size() > 100 && filtered.size() < before.size());
        assertEquals(filtered, rows());
        assertEquals(filtered, display.shown().rows().get(MetricLevel.METHOD));
    }

    // MTR-140: the filter of a large table waits for the typing to pause, and then filters once, by the last text
    public void testTheFilterOfALargeTableWaitsForTheTypingToPause() {
        display.setViewLifetime(getTestRootDisposable());
        show(largeMethodRun());
        final List<String> before = rows();
        final List<List<String>> shown = new ArrayList<>();
        model().addTableModelListener(event -> shown.add(rows()));

        type("w");
        type("wr");
        type("writer1");

        assertEquals(before, rows());
        assertFalse(model().isWorkingOutRows());
        assertNull(display.getUpdatingLayer().getText());
        final Alarm alarm = display.filterAlarm();
        assertNotNull(alarm);
        assertEquals(1, alarm.getActiveRequestCount());
        alarm.drainRequestsInTest();
        assertTrue(model().isWorkingOutRows());
        ResultsUpdates.waitForShown();
        assertEquals(List.of(before.stream().filter(NameFilter.of("writer1")).toList()), shown);
    }

    // A small table filters as each key is typed, also in a view; and a large one too once the view is gone
    public void testTheFilterOfASmallTableDoesNotWait() {
        final Disposable view = Disposer.newDisposable();
        Disposer.register(getTestRootDisposable(), view);
        display.setViewLifetime(view);
        show(methods());

        type("parse");

        assertEquals(2, rows().size());
        assertEquals(0, display.filterAlarm().getActiveRequestCount());
        Disposer.dispose(view);
        assertNull(display.filterAlarm());
        show(largeMethodRun());
        type("writer1");
        assertTrue(model().isWorkingOutRows());
        ResultsUpdates.waitForShown();
        assertFalse(rows().isEmpty());
        assertTrue(rows().stream().allMatch(NameFilter.of("writer1")));
    }

    // MTR-140: the Summary shows an element that the filter of a large table hides, also while the filter waits for
    // the typing to pause: the filter is cleared at once and the row selected
    public void testShowInTableClearsTheFilterOfALargeTableAtOnce() {
        display.setViewLifetime(getTestRootDisposable());
        show(largeMethodRun());
        final HotSpotTable hotSpots = display.getSummaryPanel().hotSpotTable();
        final HotSpotTableModel hotSpotRows = (HotSpotTableModel) hotSpots.getModel();
        int row = 0;
        while (hotSpotRows.levelAt(row) != MetricLevel.METHOD) {
            row++;
        }
        final String element = hotSpotRows.elementAt(row);
        for (boolean waited : new boolean[]{true, false}) {
            type("zzz");
            if (waited) {
                display.filterAlarm().drainRequestsInTest();
                ResultsUpdates.waitForShown();
                assertEquals(List.of(), rows());
            }

            assertTrue(hotSpots.showInTable(row));

            assertEquals("", display.getFilterField(MetricLevel.METHOD).getText());
            assertFalse(model().isWorkingOutRows());
            assertEquals(2_500, rows().size());
            assertEquals(element, display.getTable(MetricLevel.METHOD).selectedElement());
            ResultsUpdates.waitForShown();   // nothing left that filters again
            assertEquals(2_500, rows().size());
            assertEquals(element, display.getTable(MetricLevel.METHOD).selectedElement());
        }
    }

    // The first hot spot of a method whose name matches one text and not the other
    private int hotSpotOfAMethod(String matching, String notMatching) {
        final HotSpotTableModel hotSpotRows = (HotSpotTableModel) display.getSummaryPanel().hotSpotTable().getModel();
        for (int row = 0; row < hotSpotRows.getRowCount(); row++) {
            final String element = hotSpotRows.levelAt(row) == MetricLevel.METHOD ? hotSpotRows.elementAt(row) : "";
            if (NameFilter.of(matching).test(element) && !NameFilter.of(notMatching).test(element)) {
                return row;
            }
        }
        throw new AssertionError("No hot spot of a method that matches " + matching + " and not " + notMatching);
    }

    // MTR-140: the Summary shows an element that a broader text, which waits for the typing to pause or whose rows
    // are worked out off the EDT, leaves: the text is applied at once and kept, not cleared
    public void testShowInTableKeepsABroaderFilterThatIsNotShownYet() {
        display.setViewLifetime(getTestRootDisposable());
        show(largeMethodRun());
        final HotSpotTable hotSpots = display.getSummaryPanel().hotSpotTable();
        final int row = hotSpotOfAMethod("parser", "parser1");
        final String element = ((HotSpotTableModel) hotSpots.getModel()).elementAt(row);
        for (boolean waited : new boolean[]{false, true}) {
            type("parser1");
            display.filterAlarm().drainRequestsInTest();
            ResultsUpdates.waitForShown();
            final List<String> every = new ArrayList<>(rows());
            type("parser");
            if (waited) {
                display.filterAlarm().drainRequestsInTest();
                assertTrue(model().isWorkingOutRows());
            }
            assertFalse(rows().contains(element));

            assertTrue(hotSpots.showInTable(row));

            assertEquals("parser", display.getFilterField(MetricLevel.METHOD).getText());
            assertFalse(model().isWorkingOutRows());
            assertTrue(rows().contains(element));
            assertTrue(rows().stream().allMatch(NameFilter.of("parser")));
            assertTrue(rows().containsAll(every));
            assertEquals(element, display.getTable(MetricLevel.METHOD).selectedElement());
            ResultsUpdates.waitForShown();
            assertEquals(element, display.getTable(MetricLevel.METHOD).selectedElement());
        }
    }

    // MTR-140: the Summary shows an element while a sort is worked out off the EDT: the row is selected where the new
    // sort puts it, sorted at once
    public void testShowInTableSelectsTheRowWhereThePendingSortPutsIt() {
        show(largeMethodRun());
        final HotSpotTable hotSpots = display.getSummaryPanel().hotSpotTable();
        final int row = hotSpotOfAMethod("m", "zzz");
        final String element = ((HotSpotTableModel) hotSpots.getModel()).elementAt(row);
        final List<String> byName = rows().stream().sorted(StringUtil::naturalCompare).toList();
        model().changeSort(model().getElementColumn(), true);
        assertTrue(model().isWorkingOutRows());

        assertTrue(hotSpots.showInTable(row));

        assertFalse(model().isWorkingOutRows());
        assertEquals(byName, rows());
        final JTable table = display.getTable(MetricLevel.METHOD);
        assertEquals(byName.indexOf(element), table.getSelectedRow());
        ResultsUpdates.waitForShown();
        assertEquals(byName, rows());
        assertEquals(byName.indexOf(element), table.getSelectedRow());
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
        assertTrue(SwingUtilities.isDescendingFrom(field, display.tabOf(MetricLevel.CLASS)));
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

    // The columns may change while a menu is open, as when another view of the same profile hides one
    public void testTheItemsOfAMenuSortByTheirColumnWhereverItIsNow() {
        show(methods());
        final DefaultActionGroup menu = menu(viewColumnOf(CC));

        model().setColumnHidden(LOC, true);
        run(menu, "Sort Descending");
        assertEquals(CC, saved().getSortColumnId());
        assertEquals(List.of("B.render()", "A.parseCustomer()", "A.parseOrder()"), rows());

        model().setColumnHidden(LOC, false);
        final JTable table = display.getTable(MetricLevel.METHOD);
        table.moveColumn(viewColumnOf(CC), viewColumnOf(LOC));
        run(menu, "Sort Ascending");
        assertEquals(CC, saved().getSortColumnId());
        assertEquals(viewColumnOf(CC), table.getSelectedColumn());
    }

    public void testTheItemsOfAMenuDoNothingOnceTheirColumnIsHidden() {
        show(methods());
        display.overlayWithDiff(methods());
        ResultsUpdates.waitForShown();
        final DefaultActionGroup menu = menu(viewColumnOf(CC));
        model().changeSort(indexOf(LOC), true);
        model().setColumnHidden(CC, true);

        for (String item : List.of("Sort Ascending", "Sort Descending", "Sort by Change", "Sort by Relative Change",
                "Explain This Metric", "Hide Column")) {
            run(menu, item);
        }

        assertEquals(LOC, saved().getSortColumnId());
        assertTrue(saved().isAscending());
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

    // RES-06: what the filters hide is said, with a link that shows it

    private HiddenRowsNotice notice() {
        return display.getHiddenRowsNotice(MetricLevel.METHOD);
    }

    private String emptyText() {
        return display.getTable(MetricLevel.METHOD).getEmptyText().getText();
    }

    private List<String> footerNames() {
        final ResultsFooter footer = display.getFooter(MetricLevel.METHOD);
        final int column = footer.convertColumnIndexToView(model().getElementColumn());
        return List.of((String) footer.getValueAt(0, column), (String) footer.getValueAt(1, column));
    }

    public void testTheTabSaysHowManyRowsTheNameFilterHides() {
        english(() -> {
            show(methods());
            assertFalse(notice().getComponent().isVisible());
            assertEquals(List.of("Total", "Average"), footerNames());

            type("parse");
            assertTrue(notice().getComponent().isVisible());
            assertEquals("Rows: 2 of 3", notice().getCount().getText());
            assertEquals("Hidden rows: 1. Filters: name 'parse'.; Total and Average cover all the rows, also the hidden "
                    + "ones.", notice().getCount().getAccessibleContext().getAccessibleDescription());
            assertEquals(List.of("Total of all rows", "Average of all rows"), footerNames());
            final ResultsFooter footer = display.getFooter(MetricLevel.METHOD);
            final int name = footer.convertColumnIndexToView(model().getElementColumn());
            footer.getColumnModel().getColumn(name).setWidth(60);
            assertEquals("Average of all rows", tooltip(footer, ResultsFooter.AVERAGE_ROW, name));
            footer.getColumnModel().getColumn(name).setWidth(400);
            assertNull(tooltip(footer, ResultsFooter.AVERAGE_ROW, name));

            type("zzz");
            assertEquals("Rows: 0 of 3", notice().getCount().getText());
            assertEquals("No row has a name that matches 'zzz'", emptyText());

            notice().getLink().doClick();
            assertEquals("", display.getFilterField(MetricLevel.METHOD).getText());
            assertEquals(3, rows().size());
            assertFalse(notice().getComponent().isVisible());
            assertEquals("Nothing to show", emptyText());
            assertEquals(List.of("Total", "Average"), footerNames());
        });
        spanish(() -> {
            show(methods());
            type("parse");
            assertEquals("Filas: 2 de 3", notice().getCount().getText());
            assertEquals("Mostrar todas las filas", notice().getLink().getText());
            assertEquals(List.of("Total de todas las filas", "Media de todas las filas"), footerNames());
        });
    }

    // The threshold filter is remembered by the settings: the link turns it off there too, as its button does
    public void testTheTabSaysHowManyRowsTheThresholdsHide() {
        final boolean remembered = StauMetroConfig.getInstance().isShowOnlyWarnings();
        try {
            StauMetroConfig.getInstance().setShowOnlyWarnings(true);
            english(() -> {
                display.setShowOnlyWarnings(true);
                final MetricsRun run = methods();
                run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "C.bad()", 25.0);
                show(run);
                assertEquals(List.of("C.bad()"), rows());
                assertEquals("Rows: 1 of 4", notice().getCount().getText());
                assertTrue(notice().getCount().getAccessibleContext().getAccessibleDescription()
                        .startsWith("Hidden rows: 3. Filters: Show Only Rows Beyond a Threshold."));

                type("render");
                assertEquals("No row passes the filters: Show Only Rows Beyond a Threshold · name 'render'",
                        emptyText());

                display.updateMetricsResults(methods());   // now without a value beyond a threshold
                ResultsUpdates.waitForShown();
                assertEquals("No row is beyond a threshold", emptyText());
                assertEquals("Rows: 0 of 3", notice().getCount().getText());

                notice().getLink().doClick();
                ResultsUpdates.waitForShown();
                assertEquals(3, rows().size());
                assertFalse(display.isShowOnlyWarnings());
                assertFalse(StauMetroConfig.getInstance().isShowOnlyWarnings());
                assertFalse(notice().getComponent().isVisible());
            });
        } finally {
            StauMetroConfig.getInstance().setShowOnlyWarnings(remembered);
        }
    }

    public void testTheTabSaysHowManyRowsDidNotChange() {
        english(() -> {
            show(methods());
            display.overlayWithDiff(methods());
            ResultsUpdates.waitForShown();
            display.setShowOnlyChanged(true);

            assertEquals("No row changed in this comparison", emptyText());
            assertEquals("Rows: 0 of 3", notice().getCount().getText());
            notice().getLink().doClick();
            assertFalse(display.isShowOnlyChanged());
            assertEquals(3, rows().size());
        });
    }

    // Its rows are worked out off the EDT, and the count follows them when they come
    public void testTheCountOfALargeTableFollowsItsRows() {
        english(() -> {
            show(largeMethodRun());
            type("Parser");
            ResultsUpdates.waitForShown();

            assertEquals(1250, rows().size());
            assertEquals("Rows: 1,250 of 2,500", notice().getCount().getText());
            notice().getLink().doClick();
            ResultsUpdates.waitForShown();
            assertFalse(notice().getComponent().isVisible());
        });
    }

    // Of a package that a comparison does not compare, one that only the snapshot has is no row that a filter hides
    public void testTheRowsThatAreNotComparedAreNotHiddenByAFilter() {
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.PACKAGE).postValue(
                stau.metro.metrics.packages.PackageMetrics.LINES_OF_CODE, "p", 3.0);
        run.setScope(new ChangedFilesScope(getProject(), "main", null));
        final MetricsRun snapshot = new MetricsRun();
        for (final String name : List.of("p", "q")) {
            snapshot.getResults(MetricLevel.PACKAGE).postValue(
                    stau.metro.metrics.packages.PackageMetrics.LINES_OF_CODE, name, 3.0);
        }
        show(run);
        display.overlayWithDiff(snapshot);
        ResultsUpdates.waitForShown();

        assertEquals(1, display.getTable(MetricLevel.PACKAGE).getRowCount());
        assertFalse(display.getHiddenRowsNotice(MetricLevel.PACKAGE).getComponent().isVisible());
    }
}
