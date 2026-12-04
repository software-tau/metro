package stau.metro.ui.results;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;
import stau.metro.i18n.MetroBundle;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.settings.MetricDisplaySpecification;

import javax.swing.*;

public class ResultsTableNavigatorTest extends BasePlatformTestCase {

    // The profile the results are shown with
    private static MetricsProfile selectedProfile() {
        return MetricsProfileRepository.getInstance().getSelectedProfile();
    }

    private JTable table;
    private MetricTableModel model;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricsRun run = new MetricsRun();
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        methods.postValue(cc, "A.a()", 1.0);
        methods.postValue(cc, "A.b()", 5.0);
        methods.postValue(cc, "A.c()", 3.0);
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
        ResultsUpdates.waitForShown();
        table = display.getTable(MetricLevel.METHOD);
        model = (MetricTableModel) table.getModel();
    }

    private String selectedElement() {
        return (String) model.getValueAt(table.convertRowIndexToModel(table.getSelectedRow()), model.getElementColumn());
    }

    private int metricColumn() {
        return model.getElementColumn() == 0 ? 1 : 0;
    }

    public void testSelectsTheElementAfterSorting() {
        model.changeSort(metricColumn(), false);

        assertTrue(ResultsTableNavigator.select(table, "A.c()"));
        assertEquals("A.c()", selectedElement());
        assertEquals(1, table.getSelectedRow());
    }

    public void testSelectsAgainAfterAnotherSort() {
        model.changeSort(metricColumn(), true);

        assertTrue(ResultsTableNavigator.select(table, "A.b()"));
        assertEquals("A.b()", selectedElement());
        assertEquals(2, table.getSelectedRow());
    }

    public void testMissingElement() {
        assertFalse(ResultsTableNavigator.select(table, "A.gone()"));
    }

    public void testSummaryRowsAreNotElements() {
        assertFalse(ResultsTableNavigator.select(table, MetroBundle.message("ui.table.row-total")));
    }

    public void testSelectAndRevealSwitchesToTheElementsTab() {
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.a()", 1.0);
        run.getResults(MetricLevel.CLASS)
                .postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "A", 0.5);
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
        ResultsUpdates.waitForShown();
        final JTabbedPane tabs = display.getTabbedPane();
        assertEquals(0, tabs.getSelectedIndex());
        final JTable classTable = display.getTable(MetricLevel.CLASS);

        assertTrue(ResultsTableNavigator.selectAndReveal(classTable, "A"));

        assertSame(display.tabOf(MetricLevel.CLASS), tabs.getSelectedComponent());
    }
}
