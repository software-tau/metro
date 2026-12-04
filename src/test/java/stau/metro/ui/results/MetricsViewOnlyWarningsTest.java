package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.util.Pair;
import com.intellij.testFramework.TestActionEvent;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;
import stau.metro.settings.StauMetroConfig;

import javax.swing.*;

import static stau.metro.testutil.Languages.english;

import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

public class MetricsViewOnlyWarningsTest extends MetricsViewTestCase {

    // U3: "Update" and "Update with differences" keep the "only warnings" filter of the first calculation
    public void testUpdatesKeepTheOnlyWarningsFilter() {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        final Supplier<MetricsRun> runs = () -> badAndOkRun(profile.getName(), cyclomatic.getMetric());
        final MetricsView view = new MetricsView(getProject());
        final JTable table = view.getMetricsDisplay().getTable(MetricLevel.METHOD);
        view.show(runs.get(), profile, new AnalysisScope(getProject()), true);
        ResultsUpdates.waitForShown();
        assertEquals(1, table.getModel().getRowCount());

        view.update(runs.get());
        ResultsUpdates.waitForShown();
        assertEquals(1, table.getModel().getRowCount());

        view.updateWithDiff(runs.get());
        ResultsUpdates.waitForShown();
        assertEquals(1, table.getModel().getRowCount());
    }

    // A run with one method over the warning threshold of v(G) (10) and one under it
    private static MetricsRun badAndOkRun(String profileName, Metric cyclomatic) {
        final MetricsRun run = new MetricsRun();
        run.setProfileName(profileName);
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(cyclomatic, "A.bad()", 25.0);
        run.getResults(MetricLevel.METHOD).postValue(cyclomatic, "A.ok()", 1.0);
        return run;
    }

    private static int shownMethods(MetricsView view) {
        final MetricTableModel model = (MetricTableModel) view.getMetricsDisplay()
                .getTable(MetricLevel.METHOD).getModel();
        return model.getResults().getMeasuredObjects().length;
    }

    private static int runMethods(MetricsRun run) {
        return run.getResults(MetricLevel.METHOD).getMeasuredObjects().length;
    }

    private static int columnOf(MetricTableModel model, Metric metric) {
        for (int column = 0; column < model.getColumnCount(); column++) {
            if (model.getColumnId(column).equals(metric.getId())) {
                return column;
            }
        }
        throw new AssertionError("No column " + metric.getId());
    }

    // MTR-40: the Total and the Average of the footer are those of the whole run, not of the rows shown
    public void testTheFooterTotalsTheWholeRunWithTheFilterOn() {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        final MetricsView view = new MetricsView(getProject());
        view.show(badAndOkRun(profile.getName(), cyclomatic.getMetric()), profile,
                new AnalysisScope(getProject()), true);
        ResultsUpdates.waitForShown();
        assertEquals(1, shownMethods(view));

        final MetricsDisplay display = view.getMetricsDisplay();
        final MetricTableModel model = (MetricTableModel) display.getTable(MetricLevel.METHOD).getModel();
        final int column = columnOf(model, cyclomatic.getMetric());
        assertEquals(26.0, model.getSummaryValueAt(column, true));
        assertEquals(13.0, model.getSummaryValueAt(column, false));
        // the footer shows its two rows under the one row with a warning
        final ResultsFooter footer = display.getFooter(MetricLevel.METHOD);
        assertEquals(2, footer.getRowCount());
        assertEquals(26.0, footer.getValueAt(ResultsFooter.TOTAL_ROW, column));
        assertEquals(13.0, footer.getValueAt(ResultsFooter.AVERAGE_ROW, column));

        // and it is the same with the filter off
        view.setShowOnlyWarnings(false);
        ResultsUpdates.waitForShown();
        final MetricTableModel unfiltered = (MetricTableModel) display.getTable(MetricLevel.METHOD).getModel();
        assertEquals(26.0, unfiltered.getSummaryValueAt(column, true));
        assertEquals(13.0, unfiltered.getSummaryValueAt(column, false));
    }

    // MTR-40: with a comparison, the Total and the Average of both sides are those of the whole runs
    public void testTheFooterTotalsTheWholeRunsOfAComparisonWithTheFilterOn() {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        final MetricsView view = new MetricsView(getProject());
        view.show(badAndOkRun(profile.getName(), cyclomatic.getMetric()), profile,
                new AnalysisScope(getProject()), true);
        ResultsUpdates.waitForShown();
        view.updateWithDiff(badAndOkRun(profile.getName(), cyclomatic.getMetric()));
        ResultsUpdates.waitForShown();

        final MetricTableModel model = (MetricTableModel) view.getMetricsDisplay()
                .getTable(MetricLevel.METHOD).getModel();
        assertEquals(1, model.getRowCount());
        final int column = columnOf(model, cyclomatic.getMetric());
        assertEquals(Pair.create(26.0, 26.0), model.getSummaryValueAt(column, true));
        assertEquals(Pair.create(13.0, 13.0), model.getSummaryValueAt(column, false));
    }

    // U-02 (a): "only warnings" filters the rows shown, and a new threshold filters the whole run again
    public void testRefreshThresholdsFiltersTheWholeRunAgain() {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        final MetricsView view = new MetricsView(getProject());
        view.show(badAndOkRun(profile.getName(), cyclomatic.getMetric()), profile,
                new AnalysisScope(getProject()), true);
        ResultsUpdates.waitForShown();
        assertEquals(1, shownMethods(view));

        cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(0.5));
        view.refreshThresholds();
        ResultsUpdates.waitForShown();

        assertEquals(2, shownMethods(view));
    }

    // U-02 (a): the same when the profile of the run is saved
    public void testAChangedProfileFiltersTheWholeRunAgain() {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(30));
        cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, ThresholdSetting.OFF);
        final MetricsView view = new MetricsView(getProject());
        view.show(badAndOkRun(profile.getName(), cyclomatic.getMetric()), profile,
                new AnalysisScope(getProject()), true);
        ResultsUpdates.waitForShown();
        assertEquals(0, shownMethods(view));

        cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(0.5));
        persist(profile);

        assertEquals(2, shownMethods(view));
    }

    // U-02 (b), (c): snapshots and exports write the whole run, and the Summary counts every element
    public void testOnlyWarningsKeepsTheWholeRunForSnapshotsExportsAndTheSummary() {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        english(() -> {
            final MetricsView view = new MetricsView(getProject());
            view.show(badAndOkRun(profile.getName(), cyclomatic.getMetric()), profile,
                    new AnalysisScope(getProject()), true);
            ResultsUpdates.waitForShown();
            assertEquals(1, shownMethods(view));

            // CreateSnapshotAction and ExportAction write getCurrentRun()
            assertEquals(2, runMethods(view.getCurrentRun()));
            final String global = view.getMetricsDisplay().getSummaryPanel().globalLineText();
            assertTrue(global, global.startsWith("Elements with problems: 1 of 2 "));
        });
    }

    // U-02 (d): Update and Update with Differences compare whole runs
    public void testUpdatesCompareWholeRuns() {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        final MetricsView view = new MetricsView(getProject());
        view.show(badAndOkRun(profile.getName(), cyclomatic.getMetric()), profile,
                new AnalysisScope(getProject()), true);
        ResultsUpdates.waitForShown();

        view.update(badAndOkRun(profile.getName(), cyclomatic.getMetric()));
        ResultsUpdates.waitForShown();
        assertEquals(2, runMethods(view.getCurrentRun()));

        view.updateWithDiff(badAndOkRun(profile.getName(), cyclomatic.getMetric()));
        ResultsUpdates.waitForShown();
        assertEquals(2, runMethods(view.getCurrentRun()));
        final MetricsRun snapshot = view.getMetricsDisplay().getSnapshotRun();
        assertNotNull(snapshot);
        assertEquals(2, runMethods(snapshot));
        assertEquals(1, shownMethods(view));
    }

    private static MetricsRun runOf(String profileName, Metric cyclomatic, double a, double b) {
        final MetricsRun run = new MetricsRun();
        run.setProfileName(profileName);
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(cyclomatic, "A.m()", a);
        run.getResults(MetricLevel.METHOD).postValue(cyclomatic, "B.m()", b);
        return run;
    }

    // The value pairs (current, snapshot) of the element rows of the method table, by element
    private static Map<String, Object> shownPairs(MetricsView view) {
        final MetricTableModel model = (MetricTableModel) view.getMetricsDisplay()
                .getTable(MetricLevel.METHOD).getModel();
        final Map<String, Object> pairs = new TreeMap<>();
        final int column = model.getElementColumn() == 0 ? 1 : 0;
        for (int row = 0; row < model.getRowCount(); row++) {
            final Object element = model.getValueAt(row, model.getElementColumn());
            if (element instanceof String name && name.contains(".")) {
                pairs.put(name, model.getValueAt(row, column));
            }
        }
        return pairs;
    }

    // R2-1: "only warnings" in a comparison keeps on both sides the elements with a warning in either run
    public void testOnlyWarningsComparesTheSameElementsOnBothSides() {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(10));
        final Metric metric = cyclomatic.getMetric();
        final Map<String, Object> expected = Map.of(
                "A.m()", Pair.create(12.0, 5.0),
                "B.m()", Pair.create(8.0, 15.0));

        final MetricsView diffView = new MetricsView(getProject());
        diffView.show(runOf(profile.getName(), metric, 5, 15), profile, new AnalysisScope(getProject()), true);
        ResultsUpdates.waitForShown();
        diffView.updateWithDiff(runOf(profile.getName(), metric, 12, 8));
        ResultsUpdates.waitForShown();
        assertEquals(expected, shownPairs(diffView));

        final MetricsView overlayView = new MetricsView(getProject());
        overlayView.show(runOf(profile.getName(), metric, 12, 8), profile, new AnalysisScope(getProject()), true);
        ResultsUpdates.waitForShown();
        overlayView.reloadAsDiff(runOf(profile.getName(), metric, 5, 15));
        ResultsUpdates.waitForShown();
        assertEquals(expected, shownPairs(overlayView));
        overlayView.update(runOf(profile.getName(), metric, 12, 8));
        ResultsUpdates.waitForShown();
        assertEquals(expected, shownPairs(overlayView));
    }

    // The toggle changes the settings: each test puts back the value it found
    private static void restoringTheSetting(Runnable test) {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        final boolean before = config.isShowOnlyWarnings();
        try {
            test.run();
        } finally {
            config.setShowOnlyWarnings(before);
            ResultsUpdates.waitForShown();
        }
    }

    public void testTheToggleFiltersAndRestoresWithoutCalculatingAgain() {
        restoringTheSetting(() -> {
            final MetricInstance cyclomatic = enabledCyclomatic(profile);
            final MetricsView view = new MetricsView(getProject());
            final JTable table = view.getMetricsDisplay().getTable(MetricLevel.METHOD);
            view.show(badAndOkRun(profile.getName(), cyclomatic.getMetric()), profile,
                    new AnalysisScope(getProject()), false);
            ResultsUpdates.waitForShown();
            assertEquals(2, table.getModel().getRowCount());   // two methods

            view.setShowOnlyWarnings(true);
            ResultsUpdates.waitForShown();
            assertEquals(1, table.getModel().getRowCount());
            assertTrue(view.isShowOnlyWarnings());
            assertTrue(StauMetroConfig.getInstance().isShowOnlyWarnings());
            assertEquals(2, runMethods(view.getCurrentRun()));   // the whole run is kept

            view.setShowOnlyWarnings(false);
            ResultsUpdates.waitForShown();
            assertEquals(2, table.getModel().getRowCount());
            assertFalse(view.isShowOnlyWarnings());
            assertFalse(StauMetroConfig.getInstance().isShowOnlyWarnings());
        });
    }

    public void testTheToggleKeepsAComparison() {
        restoringTheSetting(() -> {
            final MetricInstance cyclomatic = enabledCyclomatic(profile);
            final MetricsView view = new MetricsView(getProject());
            final JTable table = view.getMetricsDisplay().getTable(MetricLevel.METHOD);
            view.show(badAndOkRun(profile.getName(), cyclomatic.getMetric()), profile,
                    new AnalysisScope(getProject()), false);
            ResultsUpdates.waitForShown();
            view.updateWithDiff(badAndOkRun(profile.getName(), cyclomatic.getMetric()));
            ResultsUpdates.waitForShown();

            view.setShowOnlyWarnings(true);
            ResultsUpdates.waitForShown();

            assertTrue(view.hasDiffOverlay());
            assertEquals(1, table.getModel().getRowCount());
        });
    }

    public void testTheToggleWithNothingBeyondAThresholdEmptiesTheTablesOnly() {
        restoringTheSetting(() -> {
            final MetricInstance cyclomatic = enabledCyclomatic(profile);
            final MetricsRun run = new MetricsRun();
            run.setProfileName(profile.getName());
            run.setTimestamp(new TimeStamp());
            run.getResults(MetricLevel.METHOD).postValue(cyclomatic.getMetric(), "A.ok()", 1.0);
            final MetricsView view = new MetricsView(getProject());
            final MetricsDisplay display = view.getMetricsDisplay();
            final JTable table = display.getTable(MetricLevel.METHOD);
            view.show(run, profile, new AnalysisScope(getProject()), false);
            ResultsUpdates.waitForShown();
            final String message = display.getSummaryPanel().messageText();
            final String global = display.getSummaryPanel().globalLineText();

            view.setShowOnlyWarnings(true);
            ResultsUpdates.waitForShown();

            assertEquals(0, table.getModel().getRowCount());
            assertTrue(MetricsDisplayTestCase.tabOf(display, MetricLevel.METHOD) >= 0);   // the tab stays
            assertEquals(message, display.getSummaryPanel().messageText());
            assertEquals(global, display.getSummaryPanel().globalLineText());
        });
    }

    public void testTheActionReadsAndWritesItsView() {
        restoringTheSetting(() -> {
            final MetricsView view = new MetricsView(getProject());
            final ToggleOnlyWarningsAction action = new ToggleOnlyWarningsAction(view);
            final AnActionEvent event = TestActionEvent.createTestEvent(action);
            view.setShowOnlyWarnings(false);
            ResultsUpdates.waitForShown();
            assertFalse(action.isSelected(event));
            view.setShowOnlyWarnings(true);
            ResultsUpdates.waitForShown();
            assertTrue(action.isSelected(event));

            action.setSelected(event, false);
            ResultsUpdates.waitForShown();
            assertFalse(view.isShowOnlyWarnings());
            action.setSelected(event, true);
            ResultsUpdates.waitForShown();
            assertTrue(view.isShowOnlyWarnings());
        });
    }
}
