package stau.metro.ui.results;

import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.LeftOut;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.RunHistory;
import stau.metro.run.TimeStamp;
import stau.metro.settings.ExcludedCode;
import stau.metro.settings.RunSettings;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// MTR-82: the evolution of a column over the runs of the history with the same scope and profile, and the run shown.
public class EvolutionCollectorTest extends BasePlatformTestCase {

    private RunHistory history;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        history = RunHistory.inDirectory(FileUtil.createTempDirectory("evolution", null, true).toPath(),
                () -> true, () -> 20);
    }

    private static Metric registered(Metric metric) {
        final Metric registered = MetricsProfileRepository.getInstance().getMetric(metric.getId());
        assertNotNull(registered);
        return registered;
    }

    private static Metric lines() {
        return registered(MethodMetrics.LINES_OF_CODE);
    }

    /// A run of the minute, with the lines of code of each method
    private static MetricsRun run(int minute, String scopeKey, double... lines) {
        final MetricsRun run = new MetricsRun();
        run.setTimestamp(new TimeStamp(String.format("Fri, 4 Dec 2026 10:%02d:00 +01:00 [Europe/Madrid]", minute)));
        run.setProfileName("Mine");
        run.setProfileKey("user:Mine");
        run.setScopeName("Project");
        run.setScopeKey(scopeKey);
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        for (int i = 0; i < lines.length; i++) {
            methods.postValue(lines(), "A.m" + i + "()", lines[i]);
        }
        return run;
    }

    private static List<Double> totals(EvolutionData data) {
        return data.points().stream().map(EvolutionData.Point::total).toList();
    }

    // The acceptance check of the card: calculate, change the code and calculate twice; the evolution has three points
    public void testThreeRunsGiveThreePointsOldestFirst() throws IOException {
        history.save(run(1, "project", 10, 20));
        history.save(run(2, "project", 10, 30));
        final MetricsRun current = run(3, "project", 10, 30, 5);
        history.save(current);

        final EvolutionData data = EvolutionCollector.collect(history, current, lines(), "A.m1()");

        assertEquals(List.of(30.0, 40.0, 45.0), totals(data));
        assertEquals(List.of(15.0, 20.0, 15.0), data.points().stream().map(EvolutionData.Point::mean).toList());
        assertEquals(List.of(20.0, 30.0, 30.0), data.points().stream().map(EvolutionData.Point::value).toList());
        assertEquals(List.of(false, false, true),
                data.points().stream().map(EvolutionData.Point::current).toList());
        assertEquals("A.m1()", data.element());
        assertEquals(List.of(EvolutionData.Series.ELEMENT, EvolutionData.Series.TOTAL, EvolutionData.Series.MEAN),
                data.series());
    }

    // With saving off, or before the save of the run shown ends, the run shown is a point all the same
    public void testTheRunShownIsAPointWhenTheHistoryDoesNotHaveIt() throws IOException {
        history.save(run(1, "project", 10));

        final EvolutionData data = EvolutionCollector.collect(history, run(2, "project", 12), lines(), null);

        assertEquals(List.of(10.0, 12.0), totals(data));
        assertNull(data.element());
        assertEquals(Arrays.asList(null, null), data.points().stream().map(EvolutionData.Point::value).toList());
        assertEquals(List.of(EvolutionData.Series.TOTAL, EvolutionData.Series.MEAN), data.series());
    }

    public void testRunsOfAnotherScopeAreLeftOut() throws IOException {
        history.save(run(1, "module:app", 100));
        history.save(run(2, "project", 10));

        final EvolutionData data = EvolutionCollector.collect(history, run(3, "project", 11), lines(), null);

        assertEquals(List.of(10.0, 11.0), totals(data));
    }

    // Joined by the line, what they were measured with would show as a change of the code
    public void testRunsMeasuredInAnotherWayAreLeftOutAndCounted() throws IOException {
        final MetricsRun otherVersion = run(1, "project", 100);
        otherVersion.setPluginVersion("0.0.1");
        final MetricsRun otherList = run(2, "project", 200);
        otherList.setExcluded(ExcludedCode.of(List.of("src/legacy")), 3);
        final MetricsRun otherOptions = run(3, "project", 300);
        otherOptions.setOptions(Set.of(RunSettings.Option.GENERATED_CODE));
        final MetricsRun failed = run(4, "project", 400);
        failed.setPartialMetrics(Set.of(lines()));
        final MetricsRun same = run(5, "project", 10);
        final MetricsRun current = run(6, "project", 12);
        for (MetricsRun run : List.of(otherVersion, otherList, otherOptions, failed, same, current)) {
            if (run != otherVersion) {
                run.setPluginVersion("9.9.9");
            }
            if (run != otherOptions) {
                run.setOptions(Set.of());
            }
            if (run != otherList) {
                run.setExcluded(ExcludedCode.of(List.of()), 0);
            }
            history.save(run);
        }

        final EvolutionData data = EvolutionCollector.collect(history, current, lines(), null);

        assertEquals(List.of(10.0, 12.0), totals(data));
        assertEquals(Map.of(LeftOut.OTHER_VERSION, 1, LeftOut.OTHER_EXCLUDED_CODE, 1, LeftOut.OTHER_OPTIONS, 1,
                LeftOut.OTHER_METRICS, 1), data.leftOut());
    }

    // The runs of the history have the values in the order of the rows, and the one shown in that of the traversal; a
    // renamed class moves its value among the others. The mean of the same values is the same: a difference in its last
    // bits would be the whole height of the chart
    public void testTheMeanOfTheSameValuesIsTheSameInEveryRun() throws IOException {
        final Metric average = registered(ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY);
        final MetricsRun first = run(1, "project");
        first.getResults(MetricLevel.CLASS).postValue(average, "A", 0.1);
        first.getResults(MetricLevel.CLASS).postValue(average, "B", 0.2);
        first.getResults(MetricLevel.CLASS).postValue(average, "C", 0.3);
        history.save(first);
        final MetricsRun renamed = run(2, "project");
        renamed.getResults(MetricLevel.CLASS).postValue(average, "B", 0.2);
        renamed.getResults(MetricLevel.CLASS).postValue(average, "C", 0.3);
        renamed.getResults(MetricLevel.CLASS).postValue(average, "D", 0.1);
        history.save(renamed);
        final MetricsRun current = run(3, "project");
        current.getResults(MetricLevel.CLASS).postValue(average, "D", 0.1);
        current.getResults(MetricLevel.CLASS).postValue(average, "C", 0.3);
        current.getResults(MetricLevel.CLASS).postValue(average, "B", 0.2);

        final List<Double> means = EvolutionCollector.collect(history, current, average, null).points().stream()
                .map(EvolutionData.Point::mean).toList();

        assertEquals(3, means.size());
        assertEquals(means.toString(), 1, Set.copyOf(means).size());
    }

    // A run of a later moment than the one shown (an older tab still open) is in the evolution, after it
    public void testTheRunShownIsInItsPlace() throws IOException {
        history.save(run(1, "project", 1));
        history.save(run(3, "project", 3));

        final EvolutionData data = EvolutionCollector.collect(history, run(2, "project", 2), lines(), null);

        assertEquals(List.of(1.0, 2.0, 3.0), totals(data));
        assertEquals(List.of(false, true, false), data.points().stream().map(EvolutionData.Point::current).toList());
    }

    // An element that is not in a run has no value there
    public void testAnElementMissingInARunHasNoValueThere() throws IOException {
        history.save(run(1, "project", 10));

        final EvolutionData data = EvolutionCollector.collect(history, run(2, "project", 10, 7), lines(), "A.m1()");

        assertEquals(Arrays.asList(null, 7.0), data.points().stream().map(EvolutionData.Point::value).toList());
    }

    // A metric without aggregation has no total and no mean: only an element can be followed
    public void testAMetricWithoutAggregationHasOnlyTheElement() {
        final Metric depth = registered(MethodMetrics.NESTING_DEPTH);
        assertEquals(stau.metro.core.Aggregation.NONE, depth.getAggregation());
        final MetricsRun current = run(1, "project");
        current.getResults(MetricLevel.METHOD).postValue(depth, "A.m()", 3.0);

        assertEquals(List.of(), EvolutionCollector.collect(history, current, depth, null).series());
        assertEquals(List.of(EvolutionData.Series.ELEMENT),
                EvolutionCollector.collect(history, current, depth, "A.m()").series());
    }

    // A package includes its subpackages, so the column has no total and no mean, nor in the runs of the history: only
    // a package can be followed, the top one for the whole of its code
    public void testARecursiveMetricHasOnlyTheElement() throws IOException {
        final Metric lines = registered(PackageMetrics.LINES_OF_CODE_RECURSIVE);
        final MetricsRun previous = run(1, "project");
        final MetricsRun current = run(2, "project");
        for (MetricsRun run : List.of(previous, current)) {
            final MetricsResult packages = run.getResults(MetricLevel.PACKAGE);
            packages.postValue(lines, "com", run == previous ? 90.0 : 100.0);
            packages.postValue(lines, "com.acme", 60.0);
        }
        history.save(previous);

        assertEquals(List.of(), EvolutionCollector.collect(history, current, lines, null).series());
        final EvolutionData data = EvolutionCollector.collect(history, current, lines, "com");
        assertEquals(List.of(EvolutionData.Series.ELEMENT), data.series());
        assertEquals(List.of(90.0, 100.0), data.points().stream().map(EvolutionData.Point::value).toList());
    }
}
