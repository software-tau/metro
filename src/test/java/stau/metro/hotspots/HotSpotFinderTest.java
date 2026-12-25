package stau.metro.hotspots;

import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.PlainTestCase;
import stau.metro.testutil.TestMetric;
import stau.metro.thresholds.Severity;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public class HotSpotFinderTest extends PlainTestCase {

    // Catalog thresholds (all "above"): v(G) warning 10 / error 20 (COMPLEXITY); NBD warning 3 / error 5
    // (COMPLEXITY); NCLOC warning 30 / error 100 (SIZE); cycles between packages error 0 (COUPLING).
    private static final Metric CC = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private static final Metric NESTING = MethodMetrics.NESTING_DEPTH;
    private static final Metric SLOC = MethodMetrics.SOURCE_LINES_OF_CODE;
    private static final Metric LOC = MethodMetrics.LINES_OF_CODE;
    private static final Metric CYCLES = PackageMetrics.NUM_CYCLIC_DEPENDENCIES;

    private static final Metric OUTSIDE_CATALOG = TestMetric.outsideCatalog(MetricLevel.METHOD);

    private static MetricsProfile profile(Metric... metrics) {
        final List<MetricInstance> instances = new ArrayList<>();
        for (Metric metric : metrics) {
            instances.add(new MetricInstance(metric));
        }
        return new MetricsProfile("test", instances);
    }

    private static MetricsProfile enabledProfile(Metric... metrics) {
        return BackgroundRun.enabledProfile("test", metrics);
    }

    private static void post(MetricsRun run, Metric metric, String element, double value) {
        run.getResults(metric.getLevel()).postValue(metric, element, value);
    }

    private static HotSpot spot(HotSpotReport report, String element) {
        return report.hotSpots().stream().filter(hotSpot -> hotSpot.element().equals(element)).findFirst()
                .orElseThrow(() -> new AssertionError("No hot spot " + element));
    }

    private static List<String> order(HotSpotReport report) {
        return report.hotSpots().stream().map(HotSpot::element).toList();
    }

    public void testWorstSeverityCountAndExcess() {
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.m()", 25);
        post(run, NESTING, "A.m()", 4);
        post(run, SLOC, "A.m()", 10);

        final HotSpotReport report = HotSpotFinder.find(run, null, profile(CC, NESTING, SLOC));

        assertEquals(1, report.hotSpots().size());
        final HotSpot hotSpot = spot(report, "A.m()");
        assertEquals(MetricLevel.METHOD, hotSpot.level());
        assertEquals(Severity.ERROR, hotSpot.severity());
        assertEquals(2, hotSpot.count());
        assertSame(CC, hotSpot.crossings().get(0).metric());
        assertEquals(ThresholdLevel.ERROR, hotSpot.crossings().get(0).limit().level());
        assertEquals(20.0, hotSpot.crossings().get(0).limit().value(), 1e-12);
        assertEquals(0.25, hotSpot.crossings().get(0).excess(), 1e-12);
        assertEquals(Severity.WARNING, hotSpot.crossings().get(1).severity());
        // the warning of the nesting is a third beyond its limit, but the hot spot is an error for v(G)
        assertEquals(0.25, hotSpot.maxExcess(), 1e-12);
        assertSame(CC, hotSpot.mostExceeded().metric());
        assertEquals(Change.NONE, hotSpot.change());
        assertEquals(1, report.errorCount());
        assertFalse(report.hasSnapshot());
    }

    public void testOrderBySeverityThenExcessThenCount() {
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.warn2()", 12);
        post(run, NESTING, "A.warn2()", 4);
        post(run, CC, "A.err1big()", 40);
        post(run, CC, "A.err1small()", 22);
        post(run, CC, "A.err2()", 21);
        post(run, NESTING, "A.err2()", 6);
        post(run, CC, "A.warn1()", 11);
        post(run, CC, "A.ok()", 3);

        final HotSpotReport report = HotSpotFinder.find(run, null, profile(CC, NESTING));

        assertEquals(List.of("A.err1big()", "A.err2()", "A.err1small()", "A.warn2()", "A.warn1()"), order(report));
    }

    // ONB-06: a warning over a small limit, 60 times it, says nothing of how bad the error of another metric is
    public void testAWarningWithASmallLimitDoesNotPutAnErrorBeforeAWorseOne() {
        final MetricInstance small = new MetricInstance(SLOC);
        small.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(1));
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.slightly()", 21);
        post(run, SLOC, "A.slightly()", 60);
        post(run, CC, "B.twice()", 40);
        post(run, SLOC, "C.warning()", 90);

        final HotSpotReport report = HotSpotFinder.find(run, null,
                new MetricsProfile("test", List.of(new MetricInstance(CC), small)));

        assertEquals(List.of("B.twice()", "A.slightly()", "C.warning()"), order(report));
        assertEquals(0.05, spot(report, "A.slightly()").maxExcess(), 1e-12);
        // without errors, the largest among the warnings
        assertEquals(89.0, spot(report, "C.warning()").maxExcess(), 1e-12);
    }

    public void testWithTheSameExcessMoreMetricsGoFirst() {
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.one()", 40);
        post(run, CC, "B.two()", 40);
        post(run, NESTING, "B.two()", 6);

        final HotSpotReport report = HotSpotFinder.find(run, null, profile(CC, NESTING));

        assertEquals(List.of("B.two()", "A.one()"), order(report));
    }

    public void testTiesAreOrderedByLevelThenName() {
        final MetricsRun run = new MetricsRun();
        post(run, CYCLES, "p", 1);
        post(run, CC, "B.m()", 40);
        post(run, CC, "A.m()", 40);

        final HotSpotReport report = HotSpotFinder.find(run, null, profile(CC, CYCLES));

        assertEquals(List.of("A.m()", "B.m()", "p"), order(report));
    }

    public void testSameNameInTwoLevelsGivesTwoRows() {
        final Metric interfaceMethods = InterfaceMetrics.NUM_COMMANDS;
        final MetricInstance custom = new MetricInstance(interfaceMethods);
        custom.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(1));
        final MetricsRun run = new MetricsRun();
        post(run, NESTING, "Shape", 4);
        post(run, interfaceMethods, "Shape", 3);

        final HotSpotReport report = HotSpotFinder.find(run, null,
                new MetricsProfile("test", List.of(new MetricInstance(NESTING), custom)));

        assertEquals(2, report.hotSpots().size());
        assertEquals(Set.of(MetricLevel.METHOD, MetricLevel.INTERFACE),
                report.hotSpots().stream().map(HotSpot::level).collect(Collectors.toSet()));
    }

    public void testExcessBelowAndOnAZeroLimit() {
        final MetricInstance coverage = new MetricInstance(ClassMetrics.PERCENT_METHODS_JAVADOCED);
        coverage.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(50));
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.CLASS).postValue(coverage.getMetric(), "A", 0.2);
        post(run, CYCLES, "p", 3);

        final HotSpotReport report = HotSpotFinder.find(run, null,
                new MetricsProfile("test", List.of(coverage, new MetricInstance(CYCLES))));

        assertEquals(0.6, spot(report, "A").maxExcess(), 1e-12);
        assertEquals(Severity.WARNING, spot(report, "A").severity());
        assertEquals(3.0, spot(report, "p").maxExcess(), 1e-12);
    }

    public void testInfinityCountsAndNaNDoesNot() {
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.big()", 1000);
        post(run, CC, "A.infinite()", Double.POSITIVE_INFINITY);
        post(run, CC, "A.nan()", Double.NaN);

        final HotSpotReport report = HotSpotFinder.find(run, null, profile(CC));

        assertEquals(List.of("A.infinite()", "A.big()"), order(report));
        assertTrue(Double.isInfinite(spot(report, "A.infinite()").maxExcess()));
    }

    public void testElementCountAndThresholds() {
        final MetricsRun onlyLoc = new MetricsRun();
        post(onlyLoc, LOC, "A.a()", 500);
        post(onlyLoc, LOC, "A.b()", 3);

        final HotSpotReport noThresholds = HotSpotFinder.find(onlyLoc, null, profile(LOC));

        assertFalse(noThresholds.hasThresholds());
        assertTrue(noThresholds.hotSpots().isEmpty());
        assertEquals(2, noThresholds.elementCount());

        final MetricsRun healthy = new MetricsRun();
        post(healthy, CC, "A.a()", 2);
        post(healthy, CYCLES, "p", 0);

        final HotSpotReport clean = HotSpotFinder.find(healthy, null, profile(CC, CYCLES));

        assertTrue(clean.hasThresholds());
        assertTrue(clean.hotSpots().isEmpty());
        assertEquals(2, clean.elementCount());
    }

    public void testThresholdsWithoutValuesAreNotMeasured() {
        final MetricsRun run = new MetricsRun();
        post(run, LOC, "A.a()", 500);   // CC, the metric with thresholds, got no values

        final HotSpotReport report = HotSpotFinder.find(run, null, enabledProfile(CC, LOC));

        assertFalse(report.hasThresholds());
        assertTrue(report.profileHasThresholds());
    }

    public void testAMetricDisabledAfterTheRunKeepsItsHotSpots() {
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.m()", 25);
        final MetricsProfile profile = enabledProfile(CC);
        profile.getMetricInstance(CC).setEnabled(false);

        final HotSpotReport report = HotSpotFinder.find(run, null, profile);

        assertEquals(List.of("A.m()"), order(report));
        assertTrue(report.hasThresholds());
    }

    public void testAMetricEnabledAfterTheRunNeedsARecalculation() {
        final MetricsRun run = new MetricsRun();
        post(run, LOC, "A.a()", 500);
        run.setCalculatedMetrics(List.of(LOC));

        final HotSpotReport report = HotSpotFinder.find(run, null, enabledProfile(CC, LOC));

        assertFalse(report.hasThresholds());
        assertTrue(report.profileHasThresholds());
        assertTrue(report.needsRecalculation());
    }

    public void testACalculatedMetricWithoutValuesIsNotARecalculation() {
        final MetricsRun run = new MetricsRun();
        post(run, LOC, "A.a()", 500);
        run.setCalculatedMetrics(List.of(CC, LOC));

        final HotSpotReport report = HotSpotFinder.find(run, null, enabledProfile(CC, LOC));

        assertTrue(report.profileHasThresholds());
        assertFalse(report.needsRecalculation());
    }

    public void testARunThatDoesNotKnowWhatItCalculatedKeepsTodaysMessage() {
        final MetricsRun run = new MetricsRun();
        post(run, LOC, "A.a()", 500);

        final HotSpotReport report = HotSpotFinder.find(run, null, enabledProfile(CC, LOC));

        assertTrue(report.profileHasThresholds());
        assertFalse(report.needsRecalculation());
    }

    public void testOneMetricWithoutValuesAndOneNotCalculatedNeedsARecalculation() {
        final MetricsRun run = new MetricsRun();
        post(run, LOC, "A.a()", 500);
        run.setCalculatedMetrics(List.of(LOC, CC));

        final HotSpotReport report = HotSpotFinder.find(run, null, enabledProfile(CC, NESTING, LOC));

        assertTrue(report.needsRecalculation());
    }

    public void testSnapshotMarksNewAndWorseAndCountsResolved() {
        final MetricsRun before = new MetricsRun();
        post(before, CC, "A.same()", 25);
        post(before, CC, "A.worse()", 12);
        post(before, CC, "A.more()", 25);
        post(before, CC, "A.fixed()", 25);
        post(before, CC, "A.gone()", 30);
        post(before, CC, "A.better()", 25);
        // A snapshot computed with NBD, like the current run (NBD 1 crosses nothing)
        post(before, NESTING, "A.same()", 1);
        final MetricsRun now = new MetricsRun();
        post(now, CC, "A.same()", 25);
        post(now, CC, "A.worse()", 25);
        post(now, CC, "A.more()", 25);
        post(now, NESTING, "A.more()", 4);
        post(now, CC, "A.fixed()", 5);
        post(now, CC, "A.new()", 22);
        post(now, CC, "A.better()", 12);

        final HotSpotReport report = HotSpotFinder.find(now, before, profile(CC, NESTING));

        assertTrue(report.hasSnapshot());
        assertEquals(Change.NONE, spot(report, "A.same()").change());
        assertEquals(Change.WORSE, spot(report, "A.worse()").change());
        assertEquals(Change.WORSE, spot(report, "A.more()").change());
        assertEquals(Change.NEW, spot(report, "A.new()").change());
        assertEquals(Change.NONE, spot(report, "A.better()").change());
        assertEquals(2, report.resolvedCount());
    }

    // MTR-162: a run of the files changed since a reference did not measure the elements of the other files, which
    // are not gone; one it measured within the thresholds is resolved
    public void testAPartialRunResolvesOnlyWhatItMeasured() {
        final MetricsRun before = new MetricsRun();
        post(before, CC, "A.fixed()", 25);
        post(before, CC, "B.untouched()", 30);
        final MetricsRun now = new MetricsRun();
        post(now, CC, "A.fixed()", 5);

        assertEquals(2, HotSpotFinder.find(now, before, profile(CC), Acceptances.NONE, false).resolvedCount());
        assertEquals(1,
                HotSpotFinder.find(now, before, profile(CC), Acceptances.NONE, false, true, false).resolvedCount());
    }

    // MTR-190: a method gone from a class that the partial run measured was in a measured file: it is gone, and resolved;
    // so is a nested class, an anonymous one and a Kotlin function of such a class. A method of a class the run did not
    // measure is not, nor a key qualified with its origin
    public void testAPartialRunResolvesWhatIsGoneFromAClassItMeasured() {
        final Metric wmc = ClassMetrics.WEIGHTED_METHOD_COMPLEXITY;
        final MetricsRun before = new MetricsRun();
        post(before, CC, "p.A.gone(int)", 25);
        post(before, CC, "p.A$1.run()", 25);
        post(before, CC, "p.K.f()", 25);
        post(before, CC, "p.B.untouched()", 25);
        post(before, CC, "p.A.clash() [app]", 25);
        post(before, wmc, "p.A.Inner", 100);
        post(before, wmc, "p.Gone", 100);
        post(before, wmc, "p.A", 1);
        post(before, wmc, "p.K", 1);
        final MetricsRun now = new MetricsRun();
        post(now, CC, "p.A.kept()", 1);
        post(now, wmc, "p.A", 1);
        post(now, wmc, "p.K", 1);

        final HotSpotReport partial =
                HotSpotFinder.find(now, before, profile(CC, wmc), Acceptances.NONE, false, true, false);

        assertEquals(4, partial.resolvedCount());
    }

    // The value of a package in a partial run is that of the changed files: within the thresholds, it resolves nothing
    public void testAPartialRunResolvesNoAggregate() {
        final MetricsRun before = new MetricsRun();
        post(before, CYCLES, "demo", 1);
        final MetricsRun now = new MetricsRun();
        post(now, CYCLES, "demo", 0);

        assertEquals(1, HotSpotFinder.find(now, before, profile(CYCLES), Acceptances.NONE, false).resolvedCount());
        assertEquals(0,
                HotSpotFinder.find(now, before, profile(CYCLES), Acceptances.NONE, false, true, false).resolvedCount());
    }

    // MTR-190: a snapshot of the files changed since a reference has the values of only those files for its packages.
    // A whole run resolves none of them, nor marks one new; the methods of the snapshot it no longer has are gone, and
    // one it did not have in a class it measured is new (MTR-192)
    public void testAPartialSnapshotResolvesAndComparesNoAggregate() {
        final Metric wmc = ClassMetrics.WEIGHTED_METHOD_COMPLEXITY;
        final MetricsRun before = new MetricsRun();
        post(before, CYCLES, "demo", 1);
        post(before, CC, "A.gone()", 25);
        post(before, wmc, "A", 1);
        final MetricsRun now = new MetricsRun();
        post(now, CYCLES, "demo", 0);
        post(now, CYCLES, "other", 1);
        post(now, CC, "A.new()", 22);
        post(now, wmc, "A", 1);

        final HotSpotReport full = HotSpotFinder.find(now, before, profile(CYCLES, CC, wmc), Acceptances.NONE, false);
        final HotSpotReport partial =
                HotSpotFinder.find(now, before, profile(CYCLES, CC, wmc), Acceptances.NONE, false, false, true);

        assertEquals(2, full.resolvedCount());
        assertEquals(Change.NEW, spot(full, "other").change());
        assertEquals(1, partial.resolvedCount());
        assertEquals(Change.NONE, spot(partial, "other").change());
        assertEquals(Change.NEW, spot(partial, "A.new()").change());
    }

    // MTR-190: the package of a run of changed files is not new or worse either, its value being that of those files
    public void testAPartialRunMarksNoAggregateNewOrWorse() {
        final MetricsRun before = new MetricsRun();
        post(before, CYCLES, "demo", 0);
        post(before, CC, "A.m()", 5);
        final MetricsRun now = new MetricsRun();
        post(now, CYCLES, "demo", 1);
        post(now, CC, "A.m()", 25);

        final HotSpotReport full = HotSpotFinder.find(now, before, profile(CYCLES, CC), Acceptances.NONE, false);
        final HotSpotReport report =
                HotSpotFinder.find(now, before, profile(CYCLES, CC), Acceptances.NONE, false, true, false);

        assertEquals(Change.NEW, spot(full, "demo").change());
        assertEquals(Change.NONE, spot(report, "demo").change());
        assertEquals(Change.NEW, spot(report, "A.m()").change());
    }

    // MTR-192: a snapshot of the files changed since a reference did not measure the other files: a hot spot of one
    // of them is not compared with it, so it is not new. One of a class or interface that the snapshot measured, in a
    // file it measured, is: a method, a nested class and a function added to it. A class that another class of the
    // same name keeps apart in the snapshot (an expect and an actual class, one of main and one of test) tells no file
    public void testAPartialSnapshotMarksNewOnlyWhatIsNewInAFileItMeasured() {
        final Metric wmc = ClassMetrics.WEIGHTED_METHOD_COMPLEXITY;
        final MetricsRun before = new MetricsRun();
        before.setScopeKey("changed:main:project");
        post(before, wmc, "p.A", 1);
        post(before, CC, "p.A.kept()", 1);
        post(before, CC, "p.A.within()", 5);
        post(before, wmc, "p.K [common]", 1);
        post(before, wmc, "p.K [jvm]", 1);
        final MetricsRun now = new MetricsRun();
        post(now, wmc, "p.A", 1);
        post(now, CC, "p.A.kept()", 1);
        post(now, CC, "p.A.within()", 25);
        post(now, CC, "p.A.added(int)", 25);
        post(now, CC, "p.A$1.run()", 25);
        post(now, wmc, "p.A.Inner", 100);
        post(now, wmc, "p.B", 100);
        post(now, CC, "p.B.untouched()", 25);
        post(now, wmc, "p.K", 1);
        post(now, CC, "p.K.jvmOnly()", 25);

        for (boolean partialRun : List.of(false, true)) {
            final HotSpotReport report =
                    HotSpotFinder.find(now, before, profile(CC, wmc), Acceptances.NONE, false, partialRun, true);

            assertEquals(Change.NEW, spot(report, "p.A.within()").change());
            assertEquals(Change.NEW, spot(report, "p.A.added(int)").change());
            assertEquals(Change.NEW, spot(report, "p.A$1.run()").change());
            assertEquals(Change.NEW, spot(report, "p.A.Inner").change());
            assertEquals(Change.NONE, spot(report, "p.B").change());
            assertEquals(Change.NONE, spot(report, "p.B.untouched()").change());
            assertEquals(Change.NONE, spot(report, "p.K.jvmOnly()").change());
        }
        // compared as a whole snapshot each of them is new
        final HotSpotReport whole = HotSpotFinder.find(now, before, profile(CC, wmc));
        assertEquals(Change.NEW, spot(whole, "p.B.untouched()").change());
    }

    // MTR-192: a hot spot that is worse than in a partial snapshot is still worse, whatever file it is in
    public void testAPartialSnapshotStillMarksWhatGotWorse() {
        final MetricsRun before = new MetricsRun();
        before.setScopeKey("changed:main:project");
        post(before, CC, "p.B.m()", 12);
        final MetricsRun now = new MetricsRun();
        post(now, CC, "p.B.m()", 25);

        assertEquals(Change.WORSE, spot(HotSpotFinder.find(now, before, profile(CC), Acceptances.NONE, false, false,
                true), "p.B.m()").change());
    }

    // Of the same severity, by the same metrics: the tables show the value in bold, as what got worse
    public void testAValueFurtherBeyondTheSameThresholdIsWorse() {
        final MetricsRun before = new MetricsRun();
        post(before, CC, "A.warning()", 13);
        post(before, CC, "A.error()", 25);
        post(before, CC, "A.nearer()", 17);
        post(before, CC, "A.mixed()", 17);
        post(before, NESTING, "A.mixed()", 4);
        post(before, MethodMetrics.MAINTAINABILITY_INDEX, "A.below()", 15);
        post(before, MethodMetrics.MAINTAINABILITY_INDEX, "A.lessBelow()", 11);
        final MetricsRun now = new MetricsRun();
        post(now, CC, "A.warning()", 17);
        post(now, CC, "A.error()", 26);
        post(now, CC, "A.nearer()", 13);
        post(now, CC, "A.mixed()", 13);
        post(now, NESTING, "A.mixed()", 5);
        post(now, MethodMetrics.MAINTAINABILITY_INDEX, "A.below()", 11);
        post(now, MethodMetrics.MAINTAINABILITY_INDEX, "A.lessBelow()", 15);

        final HotSpotReport report =
                HotSpotFinder.find(now, before, profile(CC, NESTING, MethodMetrics.MAINTAINABILITY_INDEX));

        assertEquals(Change.WORSE, spot(report, "A.warning()").change());
        assertEquals(Change.WORSE, spot(report, "A.error()").change());
        assertEquals(Change.NONE, spot(report, "A.nearer()").change());
        assertEquals("one metric improved, the other got worse", Change.WORSE, spot(report, "A.mixed()").change());
        assertEquals(Change.WORSE, spot(report, "A.below()").change());
        assertEquals(Change.NONE, spot(report, "A.lessBelow()").change());
    }

    public void testMetricOnlyInTheCurrentRunDoesNotMakeHotSpotsNewOrWorse() {
        final MetricsRun before = new MetricsRun();
        post(before, CC, "A.a()", 25);
        post(before, CC, "A.b()", 3);
        final MetricsRun now = new MetricsRun();
        post(now, CC, "A.a()", 25);
        post(now, NESTING, "A.a()", 4);
        post(now, CC, "A.b()", 3);
        post(now, NESTING, "A.b()", 6);

        final HotSpotReport report = HotSpotFinder.find(now, before, profile(CC, NESTING));

        assertEquals(Change.NONE, spot(report, "A.a()").change());
        assertEquals(2, spot(report, "A.a()").count());
        assertEquals(Change.NONE, spot(report, "A.b()").change());
        assertEquals(0, report.resolvedCount());
    }

    public void testMetricOnlyInTheSnapshotResolvesNothing() {
        final MetricsRun before = new MetricsRun();
        post(before, CC, "A.a()", 25);
        post(before, NESTING, "A.a()", 4);
        post(before, NESTING, "A.b()", 6);
        final MetricsRun now = new MetricsRun();
        post(now, CC, "A.a()", 25);
        post(now, CC, "A.b()", 2);

        final HotSpotReport report = HotSpotFinder.find(now, before, profile(CC, NESTING));

        assertEquals(1, report.hotSpots().size());
        assertEquals(Change.NONE, spot(report, "A.a()").change());
        assertEquals(0, report.resolvedCount());
    }

    public void testAMetricOnlyInTheCurrentRunLeavesTheOtherChanges() {
        final MetricsRun before = new MetricsRun();
        post(before, SLOC, "A.s()", 50);
        final MetricsRun now = new MetricsRun();
        post(now, SLOC, "A.s()", 120);
        post(now, NESTING, "A.n()", 4);

        final HotSpotReport report = HotSpotFinder.find(now, before, profile(SLOC, NESTING));

        assertEquals(Change.WORSE, spot(report, "A.s()").change());
        assertEquals(Change.NONE, spot(report, "A.n()").change());
    }

    public void testWorseIsJudgedWithTheWorstCrossingNotTheFirstOne() {
        final MetricsRun before = new MetricsRun();
        post(before, CC, "A.x()", 12);      // CC warning (10)
        post(before, NESTING, "A.x()", 4);  // NBD warning (3)
        final MetricsRun now = new MetricsRun();
        post(now, CC, "A.x()", 25);         // CC error (20)
        post(now, NESTING, "A.x()", 4);

        final HotSpotReport report = HotSpotFinder.find(now, before, profile(CC, NESTING));

        assertEquals(Change.WORSE, spot(report, "A.x()").change());
    }

    public void testAMetricOutsideTheCatalogGivesHotSpots() {
        final MetricInstance outside = new MetricInstance(OUTSIDE_CATALOG);
        outside.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(5));
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.a()", 25);
        post(run, OUTSIDE_CATALOG, "A.c()", 7);

        final HotSpotReport report = HotSpotFinder.find(run, null,
                new MetricsProfile("test", List.of(new MetricInstance(CC), outside)));

        assertEquals(Severity.ERROR, spot(report, "A.c()").severity());
    }

    private static Acceptances accepted(Acceptance... acceptances) {
        return Acceptances.of(List.of(acceptances));
    }

    // MTR-89: the Summary hides what the baseline of the project accepts, and shows it again once it gets worse
    public void testAcceptedHotSpotsAreLeftOutAndCounted() {
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.known()", 25);
        post(run, CC, "A.new()", 22);
        final Acceptances acceptances = accepted(new Acceptance(CC, "A.known()", 25, "legacy"));

        final HotSpotReport report = HotSpotFinder.find(run, null, profile(CC), acceptances, false);

        assertEquals(List.of("A.new()"), order(report));
        assertEquals(1, report.acceptedCount());
        assertFalse(report.acceptedShown());
        assertTrue(report.hidesAccepted());
        assertTrue(spot(report, "A.new()").acceptances().isEmpty());
    }

    public void testAValueWorseThanAcceptedIsAHotSpotAgain() {
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.known()", 26);
        final Acceptances acceptances = accepted(new Acceptance(CC, "A.known()", 25, null));

        final HotSpotReport report = HotSpotFinder.find(run, null, profile(CC), acceptances, false);

        final HotSpot hotSpot = spot(report, "A.known()");
        assertEquals(0, report.acceptedCount());
        assertFalse(hotSpot.isAccepted());
        assertFalse(hotSpot.isAccepted(hotSpot.crossings().get(0)));
        // the acceptance stays with it, so that it can be removed or the value accepted again
        assertEquals(25.0, hotSpot.acceptanceOf(hotSpot.crossings().get(0)).value());
    }

    public void testABetterValueStaysAccepted() {
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.known()", 21);

        final HotSpotReport report = HotSpotFinder.find(run, null, profile(CC),
                accepted(new Acceptance(CC, "A.known()", 25, null)), false);

        assertEquals(List.of(), report.hotSpots());
        assertEquals(1, report.acceptedCount());
    }

    // An element with an accepted metric and another one beyond a threshold lists only the other one
    public void testAPartlyAcceptedHotSpotListsTheRest() {
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.m()", 25);
        post(run, NESTING, "A.m()", 4);

        final HotSpotReport report = HotSpotFinder.find(run, null, profile(CC, NESTING),
                accepted(new Acceptance(CC, "A.m()", 25, null)), false);

        final HotSpot hotSpot = spot(report, "A.m()");
        assertEquals(List.of(NESTING), hotSpot.crossings().stream().map(Crossing::metric).toList());
        assertEquals(Severity.WARNING, hotSpot.severity());
        assertEquals(0, report.acceptedCount());
    }

    public void testShownAcceptedHotSpotsAreMarked() {
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.m()", 25);
        post(run, NESTING, "A.m()", 4);
        post(run, CC, "B.m()", 22);
        final Acceptances acceptances =
                accepted(new Acceptance(CC, "A.m()", 25, null), new Acceptance(NESTING, "A.m()", 4, null));

        final HotSpotReport report = HotSpotFinder.find(run, null, profile(CC, NESTING), acceptances, true);

        assertEquals(List.of("A.m()", "B.m()"), order(report));
        assertTrue(spot(report, "A.m()").isAccepted());
        assertEquals(2, spot(report, "A.m()").count());
        assertFalse(spot(report, "B.m()").isAccepted());
        assertEquals(1, report.acceptedCount());
        assertTrue(report.acceptedShown());
        assertFalse(report.hidesAccepted());
    }

    public void testAnAcceptanceOfAnotherElementOrMetricDoesNotCount() {
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.m()", 25);

        final HotSpotReport report = HotSpotFinder.find(run, null, profile(CC, NESTING),
                accepted(new Acceptance(NESTING, "A.m()", 9, null), new Acceptance(CC, "A.n()", 99, null)), false);

        assertEquals(List.of("A.m()"), order(report));
        assertTrue(spot(report, "A.m()").acceptances().isEmpty());
    }

    // Compared with a snapshot, the change of a hot spot is judged on what it shows
    public void testTheChangeIgnoresWhatIsAccepted() {
        final MetricsRun before = new MetricsRun();
        post(before, CC, "A.m()", 12);
        post(before, NESTING, "A.m()", 4);
        final MetricsRun now = new MetricsRun();
        post(now, CC, "A.m()", 25);     // error now, but accepted
        post(now, NESTING, "A.m()", 4);

        final HotSpotReport report = HotSpotFinder.find(now, before, profile(CC, NESTING),
                accepted(new Acceptance(CC, "A.m()", 25, null)), false);

        assertEquals(Change.NONE, spot(report, "A.m()").change());
    }

    // The accepted crossing of the snapshot does not stand for the new one, whether the accepted are shown or not
    public void testANewCrossingNextToAnAcceptedOneIsWorse() {
        final MetricsRun before = new MetricsRun();
        post(before, CC, "A.m()", 25);
        post(before, NESTING, "A.m()", 1);
        final MetricsRun now = new MetricsRun();
        post(now, CC, "A.m()", 25);
        post(now, NESTING, "A.m()", 4);
        final Acceptances acceptances = accepted(new Acceptance(CC, "A.m()", 25, null));

        for (boolean showAccepted : new boolean[]{true, false}) {
            assertEquals(Change.WORSE, spot(HotSpotFinder.find(now, before, profile(CC, NESTING), acceptances,
                    showAccepted), "A.m()").change());
        }
        assertEquals(Change.NONE, spot(HotSpotFinder.find(now, now, profile(CC, NESTING), acceptances, false),
                "A.m()").change());
    }

    // Beyond what was accepted, of the same severity as in the snapshot
    public void testAValueWorseThanAcceptedIsWorseThanTheSnapshot() {
        final MetricsRun before = new MetricsRun();
        post(before, CC, "A.m()", 25);
        final MetricsRun now = new MetricsRun();
        post(now, CC, "A.m()", 30);
        final Acceptances acceptances = accepted(new Acceptance(CC, "A.m()", 25, null));

        assertEquals(Change.WORSE,
                spot(HotSpotFinder.find(now, before, profile(CC), acceptances, false), "A.m()").change());
        assertEquals(Change.WORSE,
                spot(HotSpotFinder.find(now, before, profile(CC), acceptances, true), "A.m()").change());
        assertEquals("already beyond it", Change.NONE,
                spot(HotSpotFinder.find(now, now, profile(CC), acceptances, false), "A.m()").change());
    }
}
