package stau.metro.ui.results;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.Toggleable;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.settings.MetricDisplaySpecification;

import javax.swing.*;
import java.util.ArrayList;
import java.util.List;

/// Two views of the results of the same profile share the layout of each table: what one hides, shows, moves, widens
/// or resets, the other shows too, and the column menu of each says what its table shows.
public class SharedLayoutTest extends MetricsDisplayTestCase {

    private static final String LOC = "method.loc";
    private static final String CC = "method.cc";
    private static final String JM = ClassMetrics.PERCENT_METHODS_JAVADOCED.getId();

    private MetricDisplaySpecification specification;
    private MetricsDisplay first;
    private MetricsDisplay second;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        specification = new MetricDisplaySpecification();
        first = new MetricsDisplay(getProject());
        second = new MetricsDisplay(getProject());
        first.followLayouts(getTestRootDisposable());
        second.followLayouts(getTestRootDisposable());
        show(first, specification);
        show(second, specification);
    }

    private static MetricsRun methodsAndClasses() {
        final MetricsRun run = new MetricsRun();
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        methods.postValue(MethodMetrics.LINES_OF_CODE, "A.a()", 10.0);
        methods.postValue(MethodMetrics.LINES_OF_CODE, "A.b()", 30.0);
        methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.a()", 4.0);
        methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.b()", 2.0);
        final MetricsResult classes = run.getResults(MetricLevel.CLASS);
        classes.postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "A", 0.5);
        classes.postValue(ClassMetrics.PERCENT_FIELDS_JAVADOCED, "A", 1.0);
        return run;
    }

    private static void show(MetricsDisplay display, MetricDisplaySpecification specification) {
        display.setMetricsResults(specification, methodsAndClasses(), selectedProfile());
        ResultsUpdates.waitForShown();
    }

    private static MetricTableModel model(MetricsDisplay display, MetricLevel level) {
        return (MetricTableModel) display.getTable(level).getModel();
    }

    private static MetricTableModel model(MetricsDisplay display) {
        return model(display, MetricLevel.METHOD);
    }

    private static List<String> shownColumns(MetricsDisplay display, MetricLevel level) {
        final JTable table = display.getTable(level);
        final List<String> ids = new ArrayList<>();
        for (int column = 0; column < table.getColumnCount(); column++) {
            ids.add(model(display, level).getColumnId(table.convertColumnIndexToModel(column)));
        }
        return ids;
    }

    private static List<String> shownColumns(MetricsDisplay display) {
        return shownColumns(display, MetricLevel.METHOD);
    }

    private static int viewColumnOf(MetricsDisplay display, String id) {
        return shownColumns(display).indexOf(id);
    }

    private DefaultActionGroup menu(MetricsDisplay display, int viewColumn) {
        return ColumnMenu.create(getProject(), display.getTable(MetricLevel.METHOD), viewColumn);
    }

    private static AnAction item(DefaultActionGroup menu, String text) {
        for (AnAction item : menu.getChildActionsOrStubs()) {
            if (text.equals(item.getTemplatePresentation().getText())) {
                return item;
            }
        }
        throw new AssertionError("No item " + text);
    }

    // The metrics whose check box is ticked in the Columns submenu of the menu of a column
    private List<String> checkedColumns(MetricsDisplay display) {
        final DefaultActionGroup columns = (DefaultActionGroup) item(menu(display, 0), "Columns");
        final List<String> checked = new ArrayList<>();
        for (AnAction toggle : columns.getChildActionsOrStubs()) {
            final AnActionEvent event = TestActionEvent.createTestEvent(toggle);
            toggle.update(event);
            if (Toggleable.isSelected(event.getPresentation())) {
                checked.add(toggle.getTemplatePresentation().getText());
            }
        }
        return checked;
    }

    private List<String> shownMetricNames(MetricsDisplay display) {
        final List<String> names = new ArrayList<>();
        final MetricTableModel model = model(display);
        for (int column = 0; column < model.getColumnCount(); column++) {
            if (!model.isElementColumn(column)) {
                final var metric = model.getMetricForColumn(column).getMetric();
                names.add(metric.getDisplayName() + " (" + metric.getAbbreviation() + ")");
            }
        }
        return names;
    }

    private void hideFromTheMenu(MetricsDisplay display, String id) {
        final int view = viewColumnOf(display, id);
        display.getTable(MetricLevel.METHOD).setColumnSelectionInterval(view, view);
        final AnAction hide = item(menu(display, view), "Hide Column");
        hide.actionPerformed(TestActionEvent.createTestEvent(hide));
    }

    public void testAColumnHiddenInOneViewIsHiddenInTheOtherAndItsMenuSaysSo() {
        hideFromTheMenu(first, CC);

        assertFalse(shownColumns(second).contains(CC));
        assertTrue(shownColumns(second).contains(LOC));
        assertEquals(shownMetricNames(second), checkedColumns(second));
        assertEquals(shownMetricNames(first), checkedColumns(first));

        // Hide Column still works in the other view
        hideFromTheMenu(second, LOC);
        assertEquals(List.of("@element"), shownColumns(first));
        assertEquals(List.of("@element"), shownColumns(second));
        assertEquals(List.of(CC, LOC), specification.getSpecification(MetricLevel.METHOD).getHiddenColumns());
    }

    public void testAColumnShownAgainInOneViewIsShownInTheOther() {
        model(first).setColumnHidden(CC, true);
        assertFalse(shownColumns(second).contains(CC));

        model(second).setColumnHidden(CC, false);

        assertTrue(shownColumns(first).contains(CC));
        assertTrue(shownColumns(second).contains(CC));
        assertEquals(shownMetricNames(first), checkedColumns(first));
        assertEquals(List.of(), specification.getSpecification(MetricLevel.METHOD).getHiddenColumns());
    }

    public void testEveryLevelFollowsItsOwnLayout() {
        model(first, MetricLevel.CLASS).setColumnHidden(JM, true);

        assertFalse(shownColumns(second, MetricLevel.CLASS).toString(),
                shownColumns(second, MetricLevel.CLASS).contains(JM));
        assertTrue(shownColumns(second).containsAll(List.of(LOC, CC)));
    }

    public void testTheOrderAndTheWidthsOfOneViewAreThoseOfTheOther() {
        final JTable table = first.getTable(MetricLevel.METHOD);
        table.getColumnModel().moveColumn(viewColumnOf(first, CC), viewColumnOf(first, LOC));
        table.getColumnModel().getColumn(viewColumnOf(first, LOC)).setWidth(177);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();

        assertEquals(shownColumns(first), shownColumns(second));
        assertEquals(177, second.getTable(MetricLevel.METHOD).getColumnModel()
                .getColumn(viewColumnOf(second, LOC)).getPreferredWidth());
    }

    public void testResetLayoutInOneViewResetsTheOtherWhichKeepsItsSort() {
        model(first).setColumnHidden(CC, true);
        assertFalse(shownColumns(second).contains(CC));
        final MetricTableModel other = model(second);
        other.changeSort(shownColumns(second).indexOf(LOC), false);

        model(first).resetLayout();

        assertTrue(shownColumns(second).contains(CC));
        assertEquals(LOC, other.getColumnId(other.getSortColumn()));
        assertFalse(other.isAscending());
    }

    public void testAViewOfAnotherProfileIsNotAffected() {
        final MetricsDisplay another = new MetricsDisplay(getProject());
        another.followLayouts(getTestRootDisposable());
        show(another, new MetricDisplaySpecification());

        model(first).setColumnHidden(CC, true);

        assertTrue(shownColumns(another).contains(CC));
        assertEquals(shownMetricNames(another), checkedColumns(another));
    }

    public void testAClosedViewNoLongerFollowsTheLayout() {
        final Disposable lifetime = Disposer.newDisposable();
        final MetricsDisplay closed = new MetricsDisplay(getProject());
        closed.followLayouts(lifetime);
        show(closed, specification);
        Disposer.dispose(lifetime);

        model(first).setColumnHidden(CC, true);

        assertTrue(shownColumns(closed).contains(CC));
    }

    private static String sortOf(MetricsDisplay display) {
        final MetricTableModel model = model(display);
        return model.getSortColumn() == MetricTableModel.NO_SORT_COLUMN ? "worst first"
                : model.getColumnId(model.getSortColumn()) + (model.isAscending() ? " ascending" : " descending");
    }

    // The sort of the table and the one saved, which the view sorted last changed for the next results
    public void testAnUpdateKeepsTheSortOfEachView() {
        model(first).changeSort(viewColumnOf(first, LOC), false);
        model(second).changeSort(viewColumnOf(second, CC), true);

        first.updateMetricsResults(methodsAndClasses());
        second.updateMetricsResults(methodsAndClasses());
        ResultsUpdates.waitForShown();
        assertEquals(LOC + " descending", sortOf(first));
        assertEquals(List.of("A.b()", "A.a()"), model(first).rowsNow());
        assertEquals(CC + " ascending", sortOf(second));

        // nor a change of the columns, here or in the other view
        final String loc = LOC + " descending";
        model(first).setColumnHidden(CC, true);
        assertEquals(loc, sortOf(first));
        assertEquals("worst first", sortOf(second));
        model(second).setColumnHidden(CC, false);
        assertEquals(loc, sortOf(first));

        first.baselineChanged();
        ResultsUpdates.waitForShown();
        assertEquals(loc, sortOf(first));

        // new results come in the sort saved last
        show(first, specification);
        assertEquals(CC + " ascending", sortOf(first));
    }

    public void testAnUpdateKeepsTheDefaultOrderOfAViewWhenAnotherIsSorted() {
        model(first).sortWorstFirst();
        model(second).changeSort(viewColumnOf(second, LOC), true);

        first.updateMetricsResults(methodsAndClasses());
        ResultsUpdates.waitForShown();

        assertEquals("worst first", sortOf(first));
    }
}
