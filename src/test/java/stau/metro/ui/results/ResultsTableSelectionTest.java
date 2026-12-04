package stau.metro.ui.results;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.MetricDefinition;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsResult;
import stau.metro.settings.MetricTableSpecification;

import java.util.HashSet;
import java.util.Set;

public class ResultsTableSelectionTest extends BasePlatformTestCase {

    private static final int ROWS = 20_000;

    private ResultsTable table;
    private MetricTableModel model;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricsResult results = new MetricsResult();
        for (int i = 0; i < ROWS; i++) {
            results.postValue(cc, "A.m" + i + "()", (double) ((i * 7919) % 1000));
        }
        model = new MetricTableModel(results, MetricLevel.METHOD, new MetricTableSpecification(),
                MetricsProfileRepository.getInstance().getSelectedProfile());
        table = new ResultsTable();
        table.setModel(model);
    }

    private Set<String> selectedElements() {
        final Set<String> elements = new HashSet<>();
        for (int row : table.getSelectedRows()) {
            elements.add(model.getMeasuredObjectAtRow(row));
        }
        return elements;
    }

    private int metricColumn() {
        return model.getElementColumn() == 0 ? 1 : 0;
    }

    public void testSelectAllIsKeptAfterSorting() {
        table.selectAll();
        final int selectedBefore = table.getSelectedRowCount();
        assertEquals(model.getElementRowCount(), selectedBefore);

        final long start = System.nanoTime();
        model.changeSort(metricColumn(), true);
        final long millis = (System.nanoTime() - start) / 1_000_000;

        assertEquals(selectedBefore, table.getSelectedRowCount());
        assertTrue("Restoring the selection took " + millis + " ms", millis < 5_000);
    }

    public void testScatteredSelectionAndLeadAreKeptAfterSorting() {
        final Set<String> chosen = new HashSet<>();
        for (int row = 0; row < model.getElementRowCount(); row += 3) {
            table.addRowSelectionInterval(row, row);
            chosen.add(model.getMeasuredObjectAtRow(row));
        }
        final int leadRow = 3 * 100;
        table.addRowSelectionInterval(leadRow, leadRow);
        final String lead = model.getMeasuredObjectAtRow(leadRow);

        model.changeSort(metricColumn(), false);

        assertEquals(chosen, selectedElements());
        final int newLead = table.getSelectionModel().getLeadSelectionIndex();
        assertEquals(lead, model.getMeasuredObjectAtRow(newLead));
        assertFalse(table.getSelectionModel().getValueIsAdjusting());
    }
}
