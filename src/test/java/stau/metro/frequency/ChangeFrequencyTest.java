package stau.metro.frequency;

import junit.framework.TestCase;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.Change;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.testutil.HotSpotFixture;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public class ChangeFrequencyTest extends TestCase {

    // v(G) 50 beyond the error at 20: an excess of 150%
    private static final HotSpot HOT_SPOT = HotSpotFixture.method("p.A.m()", 50, Change.NONE);

    private static ChangeFrequency commits(int count) {
        return new ChangeFrequency(LocalDate.of(2025, 12, 22), Map.of(MetricLevel.METHOD, Map.of("p.A.m()", count)),
                List.of());
    }

    public void testThePriorityIsTheExcessByTheCommits() {
        assertEquals(Integer.valueOf(12), commits(12).commitsOf(HOT_SPOT));
        assertEquals(18.0, commits(12).priorityOf(HOT_SPOT), 1e-9);
        assertFalse(commits(12).isEmpty());
    }

    public void testAnElementNotCountedHasNoPriority() {
        final HotSpot sameNameInAnotherLevel = HotSpotFixture.type(MetricLevel.CLASS, "p.A.m()", 50);
        assertNull(commits(12).commitsOf(sameNameInAnotherLevel));
        assertNull(commits(12).priorityOf(sameNameInAnotherLevel));
        assertNull(ChangeFrequency.NONE.priorityOf(HOT_SPOT));
        assertTrue(ChangeFrequency.NONE.isEmpty());
    }

    // Infinite by zero is not a number, which would sort anywhere
    public void testAFileThatNoCommitChangedHasNoPriorityWhateverItsExcess() {
        final HotSpot infinite = new HotSpot(MetricLevel.METHOD, "p.A.m()", List.of(new Crossing(
                MethodMetrics.CYCLOMATIC_COMPLEXITY, 3, new Limit(Side.ABOVE, ThresholdLevel.ERROR, 0,
                Source.REFERENCE), Severity.ERROR, Double.POSITIVE_INFINITY)), Change.NONE);

        assertEquals(0.0, commits(0).priorityOf(infinite));
        assertEquals(Double.POSITIVE_INFINITY, commits(1).priorityOf(infinite));
    }
}
