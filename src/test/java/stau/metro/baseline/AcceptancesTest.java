package stau.metro.baseline;

import junit.framework.TestCase;
import stau.metro.core.Metric;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.run.MetricsRun;
import stau.metro.run.RowKeys;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Source;

import java.util.List;

/// The rule of an acceptance: matched by metric and key of the row, covering a value up to the accepted one in the
/// direction of the threshold, and a baseline taken from a run.
public class AcceptancesTest extends TestCase {

    // Catalog thresholds (above): v(G) warning 10 / error 20; NBD warning 3 / error 5; LOC has none
    private static final Metric CC = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private static final Metric NESTING = MethodMetrics.NESTING_DEPTH;
    private static final Metric LOC = MethodMetrics.LINES_OF_CODE;

    private static final Limit ERROR_ABOVE_20 = new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE);
    private static final Limit WARNING_BELOW_HALF = new Limit(Side.BELOW, ThresholdLevel.WARNING, 0.5, Source.PROFILE);

    private static Acceptances accepted(Acceptance... acceptances) {
        return Acceptances.of(List.of(acceptances));
    }

    public void testAValueUpToTheAcceptedOneIsCovered() {
        final Acceptances acceptances = accepted(new Acceptance(CC, "A.m()", 25, null));

        assertTrue(acceptances.covers(CC, "A.m()", 25, ERROR_ABOVE_20));
        assertTrue("better", acceptances.covers(CC, "A.m()", 22, ERROR_ABOVE_20));
        assertFalse("worse", acceptances.covers(CC, "A.m()", 26, ERROR_ABOVE_20));
        assertFalse(acceptances.covers(CC, "A.m()", Double.NaN, ERROR_ABOVE_20));
    }

    public void testBelowAThresholdALowerValueIsWorse() {
        final Acceptance acceptance = new Acceptance("class.tcc", "A", 0.3, null);

        assertTrue(Acceptances.covers(acceptance, 0.3, WARNING_BELOW_HALF));
        assertTrue("better", Acceptances.covers(acceptance, 0.4, WARNING_BELOW_HALF));
        assertFalse("worse", Acceptances.covers(acceptance, 0.2, WARNING_BELOW_HALF));
    }

    public void testOnlyTheSameMetricAndElementMatch() {
        final Acceptances acceptances = accepted(new Acceptance(CC, "A.m()", 25, "known"));

        assertNotNull(acceptances.get(CC, "A.m()"));
        assertEquals("known", acceptances.get(CC, "A.m()").reason());
        assertNull(acceptances.get(NESTING, "A.m()"));
        assertNull(acceptances.get(CC, "A.n()"));
        assertFalse(acceptances.covers(NESTING, "A.m()", 4, ERROR_ABOVE_20));
    }

    // A renamed or moved element has another key, and so does one that another module now shares a name with
    // (MTR-26): neither matches the acceptance of the old key, which stays in the file unused
    public void testARenamedOrNewlyQualifiedElementNoLongerMatches() {
        final Acceptances acceptances = accepted(new Acceptance(CC, "com.acme.Util.parse(String)", 25, null));

        assertFalse(acceptances.covers(CC, "com.acme.Util.read(String)", 25, ERROR_ABOVE_20));
        assertFalse(acceptances.covers(CC, "com.acme.io.Util.parse(String)", 25, ERROR_ABOVE_20));
        assertFalse(acceptances.covers(CC, "com.acme.Util.parse(String, int)", 25, ERROR_ABOVE_20));
        assertFalse(acceptances.covers(CC, RowKeys.qualified("com.acme.Util.parse(String)", "app"), 25,
                ERROR_ABOVE_20));

        // a qualified key is matched as it is
        final String qualified = RowKeys.qualified("com.acme.Util.parse(String)", "app");
        assertTrue(accepted(new Acceptance(CC, qualified, 25, null)).covers(CC, qualified, 25, ERROR_ABOVE_20));
    }

    public void testWithReplacesAndWithoutRemoves() {
        final Acceptances first = accepted(new Acceptance(CC, "A.m()", 25, "old"), new Acceptance(CC, "B.m()", 30, null));

        final Acceptances replaced = first.with(List.of(new Acceptance(CC, "A.m()", 27, "new")));
        assertEquals(2, replaced.size());
        assertEquals(27.0, replaced.get(CC, "A.m()").value());
        assertEquals("new", replaced.get(CC, "A.m()").reason());
        assertEquals(25.0, first.get(CC, "A.m()").value());   // immutable

        final Acceptances removed = replaced.without(List.of(Acceptance.Key.of(CC, "A.m()")));
        assertEquals(List.of(new Acceptance(CC, "B.m()", 30, null)), removed.all());
        assertSame(Acceptances.NONE, removed.without(List.of(Acceptance.Key.of(CC, "B.m()"))));
        assertSame(removed, removed.without(List.of(Acceptance.Key.of(CC, "C.m()"))));
    }

    public void testABlankReasonIsNone() {
        assertNull(new Acceptance(CC, "A.m()", 25, "  ").reason());
        assertEquals("why", new Acceptance(CC, "A.m()", 25, " why ").reason());
    }

    public void testTheOrderIsByElementThenMetric() {
        final Acceptances acceptances = accepted(new Acceptance(NESTING, "B.m()", 4, null),
                new Acceptance(CC, "B.m()", 25, null), new Acceptance(CC, "A.m()", 25, null));

        assertEquals(List.of("A.m() method.cc", "B.m() method.cc", "B.m() method.nbd"), acceptances.all().stream()
                .map(acceptance -> acceptance.element() + " " + acceptance.metricId()).toList());
    }

    public void testABaselineAcceptsEveryValueBeyondAThreshold() {
        final MetricsRun run = new MetricsRun();
        run.getResults(CC.getLevel()).postValue(CC, "A.error()", 25);
        run.getResults(CC.getLevel()).postValue(CC, "A.warning()", 12);
        run.getResults(CC.getLevel()).postValue(CC, "A.fixed()", 3);
        run.getResults(CC.getLevel()).postValue(CC, "A.reasoned()", 40);
        run.getResults(NESTING.getLevel()).postValue(NESTING, "A.error()", 2);
        run.getResults(LOC.getLevel()).postValue(LOC, "A.error()", 500);
        final MetricsProfile profile = new MetricsProfile("p",
                List.of(new MetricInstance(CC), new MetricInstance(NESTING), new MetricInstance(LOC)));
        final Acceptances before = accepted(
                new Acceptance(CC, "A.fixed()", 15, null),        // within the thresholds now: removed
                new Acceptance(CC, "A.reasoned()", 35, "parser"), // worse now: accepted again, with its reason
                new Acceptance(CC, "Other.m()", 50, "elsewhere")); // not measured by the run: kept

        final Acceptances.Baseline baseline = before.withBaselineOf(run, profile);

        assertEquals(3, baseline.accepted());
        assertEquals(List.of(
                new Acceptance(CC, "A.error()", 25, null),
                new Acceptance(CC, "A.reasoned()", 40, "parser"),
                new Acceptance(CC, "A.warning()", 12, null),
                new Acceptance(CC, "Other.m()", 50, "elsewhere")), baseline.acceptances().all());
    }

    public void testABaselineOfAHealthyRunIsEmpty() {
        final MetricsRun run = new MetricsRun();
        run.getResults(CC.getLevel()).postValue(CC, "A.m()", 3);
        final MetricsProfile profile = new MetricsProfile("p", List.of(new MetricInstance(CC)));

        final Acceptances.Baseline baseline =
                accepted(new Acceptance(CC, "A.m()", 25, null)).withBaselineOf(run, profile);

        assertEquals(0, baseline.accepted());
        assertSame(Acceptances.NONE, baseline.acceptances());
    }
}
