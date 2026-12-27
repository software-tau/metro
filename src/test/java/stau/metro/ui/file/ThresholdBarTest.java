package stau.metro.ui.file;

import junit.framework.TestCase;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Source;

import java.util.List;

/// The scale of the bar of a value against its thresholds.
public class ThresholdBarTest extends TestCase {

    private static Limit limit(Side side, double value, ThresholdLevel level) {
        return new Limit(side, level, value, Source.PROFILE);
    }

    public void testTheScaleEndsBeyondTheHighestThreshold() {
        assertEquals(25.0, ThresholdBar.end(List.of(limit(Side.ABOVE, 10, ThresholdLevel.WARNING),
                limit(Side.ABOVE, 20, ThresholdLevel.ERROR)), false), 0);
        assertEquals("a threshold of zero still has a scale", 1.0,
                ThresholdBar.end(List.of(limit(Side.ABOVE, 0, ThresholdLevel.WARNING)), false), 0);
    }

    // Of a range, the side that a value should not go above
    public void testAMetricWithThresholdsOnBothSides() {
        assertEquals(50.0, ThresholdBar.end(List.of(limit(Side.BELOW, 5, ThresholdLevel.WARNING),
                limit(Side.ABOVE, 40, ThresholdLevel.WARNING)), false), 0);
    }

    public void testAMetricThatShouldNotGoBelowHasRoomAbove() {
        assertEquals(130.0, ThresholdBar.end(List.of(limit(Side.BELOW, 65, ThresholdLevel.WARNING),
                limit(Side.BELOW, 40, ThresholdLevel.ERROR)), false), 0);
        assertEquals("a share ends at the whole", 1.0,
                ThresholdBar.end(List.of(limit(Side.BELOW, 0.6, ThresholdLevel.WARNING)), true), 0);
    }
}
