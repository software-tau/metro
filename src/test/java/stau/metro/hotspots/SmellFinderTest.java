package stau.metro.hotspots;

import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.PlainTestCase;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/// The rules of the design smells over the values of a run, and the smells of the hot spots.
public class SmellFinderTest extends PlainTestCase {

    private static final Metric CLASS_ATFD = ClassMetrics.ACCESS_TO_FOREIGN_DATA;
    private static final Metric WMC = ClassMetrics.WEIGHTED_METHOD_COMPLEXITY;
    private static final Metric TCC = ClassMetrics.TIGHT_CLASS_COHESION;
    private static final Metric ATFD = MethodMetrics.ACCESS_TO_FOREIGN_DATA;
    private static final Metric LAA = MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES;
    private static final Metric FDP = MethodMetrics.FOREIGN_DATA_PROVIDERS;
    private static final Metric LOC = MethodMetrics.LINES_OF_CODE;
    private static final Metric CC = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private static final Metric NBD = MethodMetrics.NESTING_DEPTH;
    private static final Metric NOAV = MethodMetrics.NUM_ACCESSED_VARIABLES;
    private static final Metric CINT = MethodMetrics.COUPLING_INTENSITY;
    private static final Metric CDISP = MethodMetrics.COUPLING_DISPERSION;

    private static final Map<Metric, Double> GOD_CLASS = values(CLASS_ATFD, 6, WMC, 47, TCC, 0.32);
    private static final Map<Metric, Double> FEATURE_ENVY = values(ATFD, 6, LAA, 0.32, FDP, 5);
    private static final Map<Metric, Double> BRAIN_METHOD = values(LOC, 66, CC, 4, NBD, 3, NOAV, 8);
    private static final Map<Metric, Double> INTENSIVE = values(CINT, 8, CDISP, 0.49, NBD, 2);
    private static final Map<Metric, Double> INTENSIVE_IN_ONE_CLASS = values(CINT, 6, CDISP, 0.24, NBD, 2);
    private static final Map<Metric, Double> DISPERSED = values(CINT, 8, CDISP, 0.5, NBD, 2);

    private static Map<Metric, Double> values(Object... pairs) {
        final Map<Metric, Double> values = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            values.put((Metric) pairs[i], ((Number) pairs[i + 1]).doubleValue());
        }
        return values;
    }

    @SafeVarargs
    private static Map<Metric, Double> all(Map<Metric, Double>... parts) {
        final Map<Metric, Double> values = new LinkedHashMap<>();
        Arrays.stream(parts).forEach(values::putAll);
        return values;
    }

    // The value changed, or taken away when it is null
    private static Map<Metric, Double> with(Map<Metric, Double> values, Metric metric, Double value) {
        final Map<Metric, Double> changed = new LinkedHashMap<>(values);
        if (value == null) {
            changed.remove(metric);
        } else {
            changed.put(metric, value);
        }
        return changed;
    }

    private static MetricsRun run(String element, Map<Metric, Double> values) {
        final MetricsRun run = new MetricsRun();
        post(run, element, values);
        return run;
    }

    private static void post(MetricsRun run, String element, Map<Metric, Double> values) {
        values.forEach((metric, value) -> run.getResults(metric.getLevel()).postValue(metric, element, value));
    }

    private static List<DesignSmell> smells(MetricsRun run, MetricLevel level, String element) {
        return new SmellFinder(run).smellsOf(level, element).stream().map(DetectedSmell::smell).toList();
    }

    private static List<DesignSmell> smells(Map<Metric, Double> values) {
        return smells(run("e", values), values.keySet().iterator().next().getLevel(), "e");
    }

    private static MetricsProfile profile(Metric... metrics) {
        return BackgroundRun.enabledProfile("test", metrics);
    }

    private static MetricsProfile allMetrics() {
        final List<Metric> metrics = new ArrayList<>();
        for (DesignSmell smell : DesignSmell.values()) {
            smell.metrics().stream().filter(metric -> !metrics.contains(metric)).forEach(metrics::add);
        }
        return BackgroundRun.enabledProfile("test", metrics);
    }

    public void testEachRuleAtTheLastValuesThatMeetIt() {
        assertEquals(List.of(DesignSmell.GOD_CLASS), smells(GOD_CLASS));
        assertEquals(List.of(DesignSmell.FEATURE_ENVY), smells(FEATURE_ENVY));
        assertEquals(List.of(DesignSmell.BRAIN_METHOD), smells(BRAIN_METHOD));
        assertEquals(List.of(DesignSmell.INTENSIVE_COUPLING), smells(INTENSIVE));
        assertEquals(List.of(DesignSmell.INTENSIVE_COUPLING), smells(INTENSIVE_IN_ONE_CLASS));
        assertEquals(List.of(DesignSmell.DISPERSED_COUPLING), smells(DISPERSED));
    }

    public void testAnyValueJustPastItsLimitBreaksTheRule() {
        assertNone(with(GOD_CLASS, CLASS_ATFD, 5.0));
        assertNone(with(GOD_CLASS, WMC, 46.0));
        assertNone(with(GOD_CLASS, TCC, 0.33));
        assertNone(with(FEATURE_ENVY, ATFD, 5.0));
        assertNone(with(FEATURE_ENVY, LAA, 0.33));
        assertNone(with(FEATURE_ENVY, FDP, 6.0));
        assertNone(with(BRAIN_METHOD, LOC, 65.0));
        assertNone(with(BRAIN_METHOD, CC, 3.0));
        assertNone(with(BRAIN_METHOD, NBD, 2.0));
        assertNone(with(BRAIN_METHOD, NOAV, 7.0));
        assertNone(with(INTENSIVE, CINT, 7.0));
        assertNone(with(INTENSIVE, NBD, 1.0));
        assertNone(with(INTENSIVE_IN_ONE_CLASS, CINT, 5.0));
        assertNone(with(INTENSIVE_IN_ONE_CLASS, CDISP, 0.25));
        assertNone(with(INTENSIVE_IN_ONE_CLASS, NBD, 1.0));
        assertNone(with(DISPERSED, CINT, 7.0));
        assertNone(with(DISPERSED, NBD, 1.0));
        // on the other side of half, the coupling is of the other kind
        assertEquals(List.of(DesignSmell.INTENSIVE_COUPLING), smells(with(DISPERSED, CDISP, 0.49)));
        assertEquals(List.of(DesignSmell.DISPERSED_COUPLING), smells(with(INTENSIVE, CDISP, 0.5)));
    }

    private static void assertNone(Map<Metric, Double> values) {
        assertEquals(values.toString(), List.of(), smells(values));
    }

    // TCC of a class with too few methods, CDISP of a method that calls nothing foreign, or a metric not calculated
    public void testAnElementWithoutAValueOfTheRuleDoesNotHaveTheSmell() {
        for (Map<Metric, Double> values : List.of(GOD_CLASS, FEATURE_ENVY, BRAIN_METHOD, INTENSIVE, DISPERSED)) {
            for (Metric metric : values.keySet()) {
                assertNone(with(values, metric, null));
                assertNone(with(values, metric, Double.NaN));
            }
        }
        // another element of the run has the value: this one still does not
        final MetricsRun run = run("p.Small", with(GOD_CLASS, TCC, null));
        post(run, "p.God", GOD_CLASS);
        assertEquals(List.of(), smells(run, MetricLevel.CLASS, "p.Small"));
        assertEquals(List.of(DesignSmell.GOD_CLASS), smells(run, MetricLevel.CLASS, "p.God"));
        assertEquals(List.of(), smells(run, MetricLevel.PACKAGE, "p"));
    }

    public void testARuleWithAMetricThatFailedOrIsPartialIsNotJudgedAndTheOthersAre() {
        final Map<Metric, Double> values = all(FEATURE_ENVY, BRAIN_METHOD);
        assertEquals(List.of(DesignSmell.FEATURE_ENVY, DesignSmell.BRAIN_METHOD), smells(values));

        final MetricsRun partial = run("p.A.m()", values);
        partial.setPartialMetrics(Set.of(FDP));
        assertEquals(List.of(DesignSmell.BRAIN_METHOD), smells(partial, MetricLevel.METHOD, "p.A.m()"));

        final MetricsRun failed = run("p.A.m()", values);
        failed.setFailedMetrics(Set.of(NOAV));
        assertEquals(List.of(DesignSmell.FEATURE_ENVY), smells(failed, MetricLevel.METHOD, "p.A.m()"));
    }

    public void testTheEvidenceIsOfTheFirstPartOfTheRuleThatIsMet() {
        assertEquals(List.of(7.0, 0.5, 1.0), limits(with(INTENSIVE, CDISP, 0.1)));
        assertEquals(List.of(5.0, 0.25, 1.0), limits(INTENSIVE_IN_ONE_CLASS));
        final DetectedSmell god = new SmellFinder(run("p.God", GOD_CLASS)).smellsOf(MetricLevel.CLASS, "p.God").get(0);
        assertEquals(List.of(6.0, 47.0, 0.32), god.evidence().stream().map(DetectedSmell.Evidence::value).toList());
    }

    private static List<Double> limits(Map<Metric, Double> values) {
        return new SmellFinder(run("p.A.m()", values)).smellsOf(MetricLevel.METHOD, "p.A.m()").get(0).evidence()
                .stream().map(evidence -> evidence.condition().limit()).toList();
    }

    // The gap that the plan and the help of the profile tell: CINT of 6 or 7 is within its threshold
    public void testWithTheReferenceThresholdsEverySmellIsAHotSpotButTheCouplingToOneClass() {
        for (Map<Metric, Double> values : List.of(GOD_CLASS, FEATURE_ENVY, BRAIN_METHOD, INTENSIVE, DISPERSED)) {
            final HotSpotReport report = HotSpotFinder.find(run("e", values), null, allMetrics());
            assertEquals(values.toString(), 1, report.hotSpots().size());
            assertEquals(smells(values), report.hotSpots().get(0).smells().stream().map(DetectedSmell::smell).toList());
        }
        assertEquals(List.of(), HotSpotFinder.find(run("e", INTENSIVE_IN_ONE_CLASS), null, allMetrics()).hotSpots());
    }

    // A profile without thresholds for them: the element is not added, so that the counts do not change
    public void testASmellMakesNoHotSpot() {
        final MetricsRun run = run("p.A.m()", all(FEATURE_ENVY, values(CC, 3)));
        final HotSpotReport within = HotSpotFinder.find(run, null, profile(CC));
        assertEquals(List.of(), within.hotSpots());

        final MetricsRun complex = run("p.A.m()", all(FEATURE_ENVY, values(CC, 30)));
        final HotSpot hotSpot = HotSpotFinder.find(complex, null, profile(CC)).hotSpots().get(0);
        assertEquals(1, hotSpot.count());
        assertEquals("feature-envy", hotSpot.smells().get(0).smell().id());
    }

    // The smell is of the element: accepting one of its values does not take it away while the element is listed
    public void testAnAcceptedValueKeepsTheSmellOfTheRow() {
        final MetricsRun run = run("p.God", all(GOD_CLASS, values(WMC, 60)));
        final MetricsProfile profile = profile(CLASS_ATFD, WMC, TCC);
        final HotSpot open = HotSpotFinder.find(run, null, profile).hotSpots().get(0);
        assertEquals(3, open.count());
        final Acceptances acceptances = Acceptances.of(List.of(new Acceptance(WMC, "p.God", 60, null)));
        final HotSpot rest = HotSpotFinder.find(run, null, profile, acceptances, false).hotSpots().get(0);
        assertEquals(2, rest.count());
        assertEquals(open.smells(), rest.smells());
        assertEquals(1, rest.smells().size());
    }

    public void testTheIdsAreStableAndEachRuleIsOfOneLevel() {
        assertEquals(List.of("god-class", "feature-envy", "brain-method", "intensive-coupling", "dispersed-coupling"),
                Arrays.stream(DesignSmell.values()).map(DesignSmell::id).toList());
        for (DesignSmell smell : DesignSmell.values()) {
            assertEquals(smell.id(), Set.of(smell.level()),
                    smell.metrics().stream().map(Metric::getLevel).collect(Collectors.toSet()));
        }
    }
}
