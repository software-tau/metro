package stau.metro.ui.thresholds;

import junit.framework.TestCase;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Source;

import java.util.Arrays;
import java.util.List;

public class ThresholdCountsTest extends TestCase {

    private static Limit limit(Side side, ThresholdLevel level, double value) {
        return new Limit(side, level, value, Source.PROFILE);
    }

    public void testCountsTheValuesBeyondEachLevel() {
        final ThresholdCounts counts = ThresholdCounts.of(
                List.of(limit(Side.ABOVE, ThresholdLevel.WARNING, 10), limit(Side.ABOVE, ThresholdLevel.ERROR, 20)),
                List.of(1.0, 10.0, 11.0, 20.0, 21.0, 50.0));

        assertEquals(6, counts.total());
        // 10 and 20 are on the limit, not beyond it; an element beyond the error is beyond the warning too
        assertEquals(4, counts.warning());
        assertEquals(2, counts.error());
        assertTrue(counts.hasWarning());
        assertTrue(counts.hasError());
    }

    public void testALimitBelowCountsTheValuesUnderIt() {
        final ThresholdCounts counts = ThresholdCounts.of(
                List.of(limit(Side.BELOW, ThresholdLevel.WARNING, 5), limit(Side.BELOW, ThresholdLevel.ERROR, 2)),
                List.of(1.0, 2.0, 4.0, 5.0, 9.0));

        assertEquals(5, counts.total());
        assertEquals(3, counts.warning());
        assertEquals(1, counts.error());
    }

    public void testALevelWithLimitsOnBothSidesCountsAnyOfThem() {
        final ThresholdCounts counts = ThresholdCounts.of(
                List.of(limit(Side.ABOVE, ThresholdLevel.WARNING, 10), limit(Side.BELOW, ThresholdLevel.WARNING, 2)),
                List.of(1.0, 5.0, 11.0));

        assertEquals(2, counts.warning());
        assertEquals(0, counts.error());
        assertFalse(counts.hasError());
    }

    public void testWithoutLimitsNothingIsFlaggedAndTheValuesStillCount() {
        final ThresholdCounts counts = ThresholdCounts.of(List.of(), List.of(1.0, 2.0));

        assertEquals(new ThresholdCounts(2, 0, 0, false, false), counts);
    }

    public void testElementsWithoutValueDoNotCount() {
        final ThresholdCounts counts = ThresholdCounts.of(List.of(limit(Side.ABOVE, ThresholdLevel.WARNING, 0)),
                Arrays.asList(null, Double.NaN, 3.0));

        assertEquals(1, counts.total());
        assertEquals(1, counts.warning());
    }

    public void testAnInfiniteValueIsBeyondALimitAbove() {
        final ThresholdCounts counts = ThresholdCounts.of(List.of(limit(Side.ABOVE, ThresholdLevel.WARNING, 10)),
                List.of(Double.POSITIVE_INFINITY, 1.0));

        assertEquals(2, counts.total());
        assertEquals(1, counts.warning());
    }
}
