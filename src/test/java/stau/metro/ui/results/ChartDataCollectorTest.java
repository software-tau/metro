package stau.metro.ui.results;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.catalog.Direction;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.testutil.Profiles;
import stau.metro.thresholds.Severity;
import stau.metro.ui.charts.ChangeSummary;

import javax.swing.*;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ChartDataCollectorTest extends BasePlatformTestCase {

    // The profile the results are shown with
    private static MetricsProfile selectedProfile() {
        return MetricsProfileRepository.getInstance().getSelectedProfile();
    }

    /**
     * @param nameValuePairs element name, value, element name, value…
     */
    private static MetricsRun run(Metric metric, Object... nameValuePairs) {
        final MetricsRun run = new MetricsRun();
        final MetricsResult results = run.getResults(metric.getLevel());
        for (int i = 0; i < nameValuePairs.length; i += 2) {
            results.postValue(metric, (String) nameValuePairs[i], (Double) nameValuePairs[i + 1]);
        }
        return run;
    }

    private static JTable onlyTable(MetricsDisplay display) {
        final JTabbedPane tabs = display.getTabbedPane();
        assertEquals(3, tabs.getTabCount());   // Summary, Map and the only level with results
        for (MetricLevel level : MetricLevel.values()) {
            if (display.tabOf(level) == tabs.getComponentAt(2)) {
                return display.getTable(level);
            }
        }
        throw new AssertionError("No level for the tab");
    }

    private static int columnOf(MetricTableModel model, String abbreviation) {
        for (int column = 0; column < model.getColumnCount(); column++) {
            if (!model.isElementColumn(column)
                    && model.getMetricForColumn(column).getMetric().getAbbreviation().equals(abbreviation)) {
                return column;
            }
        }
        throw new AssertionError("No column " + abbreviation);
    }

    private static Map<String, ChartElement> byName(ChartData data) {
        final Map<String, ChartElement> elements = new HashMap<>();
        for (ChartElement element : data.elements()) {
            elements.put(element.name(), element);
        }
        return elements;
    }

    private void withComplexityProfile(Runnable action) {
        Profiles.withSelected(Profiles.prebuilt("complexity"), action);
    }

    public void testCollectsEveryRowAndAssignsZones() {
        withComplexityProfile(() -> {
            final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(new MetricDisplaySpecification(),
                    run(cc, "A.ok()", 4.0, "A.warning()", 12.0, "A.error()", 23.0), selectedProfile());
            ResultsUpdates.waitForShown();
            final MetricTableModel model = (MetricTableModel) onlyTable(display).getModel();

            final ChartData data = ChartDataCollector.collect(model, columnOf(model, cc.getAbbreviation()));

            assertEquals(3, data.elements().size());
            final Map<String, ChartElement> elements = byName(data);
            assertEquals(Severity.OK, elements.get("A.ok()").currentZone());
            assertEquals(Severity.WARNING, elements.get("A.warning()").currentZone());
            assertEquals(Severity.ERROR, elements.get("A.error()").currentZone());
            assertEquals(23.0, elements.get("A.error()").current());
            assertNull(elements.get("A.error()").previous());
            assertEquals(Severity.NONE, elements.get("A.error()").previousZone());
            assertEquals(Direction.HIGHER_IS_WORSE, data.direction());
            assertEquals(2, data.limits().size());
            assertFalse(data.hasSnapshot());
        });
    }

    public void testMetricWithoutThresholdsHasNoZones() {
        withComplexityProfile(() -> {
            final MetricDefinition loc = MethodMetrics.LINES_OF_CODE;
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(new MetricDisplaySpecification(), run(loc, "A.a()", 3.0, "A.b()", 40.0),
                    selectedProfile());
            ResultsUpdates.waitForShown();
            final MetricTableModel model = (MetricTableModel) onlyTable(display).getModel();

            final ChartData data = ChartDataCollector.collect(model, columnOf(model, loc.getAbbreviation()));

            assertFalse(data.hasThresholds());
            assertEquals(Severity.NONE, byName(data).get("A.b()").currentZone());
        });
    }

    public void testSnapshotGivesPreviousValuesNewAndRemovedElements() {
        withComplexityProfile(() -> {
            final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
            final MetricsDisplay display = new MetricsDisplay(getProject());
            final MetricDisplaySpecification specification = new MetricDisplaySpecification();
            display.setMetricsResults(specification, run(cc, "A.kept()", 12.0, "A.new()", 30.0), selectedProfile());
            ResultsUpdates.waitForShown();
            display.overlayWithDiff(run(cc, "A.kept()", 4.0, "A.gone()", 25.0));
            ResultsUpdates.waitForShown();
            final MetricTableModel model = (MetricTableModel) onlyTable(display).getModel();

            final ChartData data = ChartDataCollector.collect(model, columnOf(model, cc.getAbbreviation()));

            assertTrue(data.hasSnapshot());
            final Map<String, ChartElement> elements = byName(data);
            assertEquals(3, elements.size());
            final ChartElement kept = elements.get("A.kept()");
            assertEquals(12.0, kept.current());
            assertEquals(4.0, kept.previous());
            assertEquals(Severity.WARNING, kept.currentZone());
            assertEquals(Severity.OK, kept.previousZone());
            assertNull(elements.get("A.new()").previous());
            assertNull(elements.get("A.gone()").current());
            assertEquals(Severity.ERROR, elements.get("A.gone()").previousZone());
            assertEquals(1, data.missingCount());
            assertEquals(2, data.valued().size());
        });
    }

    public void testMetricWithoutValuesInBothRunsHasNoChanges() {
        withComplexityProfile(() -> {
            final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
            final MetricDefinition nbd = MethodMetrics.NESTING_DEPTH;
            final MetricDisplaySpecification specification = new MetricDisplaySpecification();

            // Only the current run has NBD
            final MetricsRun current = run(cc, "A.a()", 12.0);
            current.getResults(MetricLevel.METHOD).postValue(nbd, "A.a()", 4.0);
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(specification, current, selectedProfile());
            ResultsUpdates.waitForShown();
            display.overlayWithDiff(run(cc, "A.a()", 4.0));
            ResultsUpdates.waitForShown();
            MetricTableModel model = (MetricTableModel) onlyTable(display).getModel();

            assertTrue(ChartDataCollector.collect(model, columnOf(model, cc.getAbbreviation())).hasSnapshot());
            final ChartData onlyNow = ChartDataCollector.collect(model, columnOf(model, nbd.getAbbreviation()));
            assertFalse(onlyNow.hasSnapshot());
            assertEquals(4.0, byName(onlyNow).get("A.a()").current());
            assertNull(byName(onlyNow).get("A.a()").previous());

            // Only the snapshot has NBD
            final MetricsRun snapshot = run(cc, "A.a()", 4.0);
            snapshot.getResults(MetricLevel.METHOD).postValue(nbd, "A.a()", 2.0);
            final MetricsDisplay other = new MetricsDisplay(getProject());
            other.setMetricsResults(specification, run(cc, "A.a()", 12.0), selectedProfile());
            ResultsUpdates.waitForShown();
            other.overlayWithDiff(snapshot);
            ResultsUpdates.waitForShown();
            model = (MetricTableModel) onlyTable(other).getModel();

            final ChartData onlyBefore = ChartDataCollector.collect(model, columnOf(model, nbd.getAbbreviation()));
            assertFalse(onlyBefore.hasSnapshot());
            assertTrue(onlyBefore.valued().isEmpty());
        });
    }

    // As the table does: a metric that the catalog has as neither good nor bad gets worse towards a limit of the profile
    public void testAMetricWithoutADirectionTakesTheOneOfItsLimits() {
        final MetricInstance instance = new MetricInstance(MethodMetrics.FOREIGN_DATA_PROVIDERS);
        final Metric metric = instance.getMetric();
        final MetricsResult now = run(metric, "A.better()", 1.0, "A.worse()", 4.0).getResults(MetricLevel.METHOD);
        final MetricsResult before = run(metric, "A.better()", 9.0, "A.worse()", 2.0).getResults(MetricLevel.METHOD);
        final List<String> rows = List.of("A.better()", "A.worse()");
        assertEquals(Direction.NEUTRAL, ChartDataCollector.collect(rows, now, before, Set.of(), MetricLevel.METHOD,
                instance).direction());

        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(3));
        final ChartData data = ChartDataCollector.collect(rows, now, before, Set.of(), MetricLevel.METHOD, instance);

        assertEquals(Direction.HIGHER_IS_WORSE, data.direction());
        assertEquals(List.of("A.worse()"), ChangeSummary.of(data.elements(), data.direction()).ranking().stream()
                .map(ChangeSummary.Row::name).toList());
    }

    public void testInfiniteValuesAreCountedApart() {
        withComplexityProfile(() -> {
            final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(new MetricDisplaySpecification(),
                    run(cc, "A.ok()", 3.0, "A.big()", 25.0, "A.inf()", Double.POSITIVE_INFINITY), selectedProfile());
            ResultsUpdates.waitForShown();
            final MetricTableModel model = (MetricTableModel) onlyTable(display).getModel();

            final ChartData data = ChartDataCollector.collect(model, columnOf(model, cc.getAbbreviation()));

            assertEquals(3, data.elements().size());
            assertEquals(1, data.outOfScale());
            assertEquals(0, data.missingCount());
            assertEquals(2, data.valued().size());
            assertNull(byName(data).get("A.inf()").current());
        });
    }

    public void testSingleElementLevelKeepsItsOnlyRow() {
        final MetricDefinition cloc = ProjectMetrics.COMMENT_LINES_OF_CODE;
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), run(cloc, "project", 1200.0), selectedProfile());
        ResultsUpdates.waitForShown();
        final MetricTableModel model = (MetricTableModel) onlyTable(display).getModel();

        final ChartData data = ChartDataCollector.collect(model, columnOf(model, cloc.getAbbreviation()));

        assertEquals(1, data.elements().size());
        assertEquals(1200.0, data.elements().get(0).current());
    }

    // The dialog switches between the metrics of the table: each has its own data, taken from the table it opened with
    public void testTheSourceOffersTheMetricsOfTheTableAndTheDataOfEach() {
        withComplexityProfile(() -> {
            final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
            final MetricDefinition nbd = MethodMetrics.NESTING_DEPTH;
            final MetricsRun current = run(cc, "A.a()", 12.0, "A.b()", 3.0);
            current.getResults(MetricLevel.METHOD).postValue(nbd, "A.a()", 4.0);
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(new MetricDisplaySpecification(), current, selectedProfile());
            ResultsUpdates.waitForShown();
            final MetricTableModel model = (MetricTableModel) onlyTable(display).getModel();

            final ChartSource source = new TableChartSource(model, columnOf(model, nbd.getAbbreviation()),
                    (metric, snapshot) -> true);

            assertEquals(nbd, source.initial());
            assertTrue(source.metrics().containsAll(List.of(cc, nbd)));
            final ChartData ofCc = source.data(cc);
            assertEquals(cc, ofCc.metric());
            assertEquals(12.0, byName(ofCc).get("A.a()").current());
            assertEquals(4.0, byName(source.data(nbd)).get("A.a()").current());
            assertNull(byName(source.data(nbd)).get("A.b()").current());
            assertSame(ofCc, source.data(cc));
        });
    }

    public void testTheSourceOffersOnlyTheMetricsWithCharts() {
        withComplexityProfile(() -> {
            final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
            final MetricDefinition nbd = MethodMetrics.NESTING_DEPTH;
            final MetricsRun current = run(cc, "A.a()", 12.0);
            current.getResults(MetricLevel.METHOD).postValue(nbd, "A.a()", 4.0);
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(new MetricDisplaySpecification(), current, selectedProfile());
            ResultsUpdates.waitForShown();
            final MetricTableModel model = (MetricTableModel) onlyTable(display).getModel();

            final ChartSource source = new TableChartSource(model, columnOf(model, cc.getAbbreviation()),
                    (metric, snapshot) -> metric.equals(cc));

            assertEquals(List.of(cc), source.metrics());
            assertThrows(IllegalArgumentException.class, () -> source.data(nbd));
        });
    }

    // The table is updated while the dialog is open: the dialog keeps the moment it opened at
    public void testTheSourceKeepsTheResultsOfTheMomentItWasMade() {
        withComplexityProfile(() -> {
            final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(new MetricDisplaySpecification(), run(cc, "A.a()", 12.0), selectedProfile());
            ResultsUpdates.waitForShown();
            final MetricTableModel model = (MetricTableModel) onlyTable(display).getModel();
            final ChartSource source = new TableChartSource(model, columnOf(model, cc.getAbbreviation()),
                    (metric, snapshot) -> true);

            model.setResults(run(cc, "A.other()", 5.0).getResults(MetricLevel.METHOD));

            final ChartData data = source.data(cc);
            assertEquals(1, data.elements().size());
            assertEquals("A.a()", data.elements().get(0).name());
            assertEquals(12.0, data.elements().get(0).current());
        });
    }

    public void testTheSourceOfOneChartDataOffersItsMetric() {
        final ChartData data = new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                List.of(), false, List.of());

        final ChartSource source = ChartSource.of(data);

        assertEquals(List.of(MethodMetrics.CYCLOMATIC_COMPLEXITY), source.metrics());
        assertEquals(MethodMetrics.CYCLOMATIC_COMPLEXITY, source.initial());
        assertSame(data, source.data(MethodMetrics.CYCLOMATIC_COMPLEXITY));
    }
}
