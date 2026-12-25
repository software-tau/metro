package stau.metro.ui.charts;

import junit.framework.TestCase;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;
import stau.metro.ui.results.ChartElement;

import java.util.ArrayList;
import java.util.List;

public class BinningTest extends TestCase {

    private static final Limit WARNING_ABOVE_10 = new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10, Source.REFERENCE);
    private static final Limit ERROR_ABOVE_20 = new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE);

    private static ChartElement element(double value, Severity zone) {
        return new ChartElement("e" + value, value, null, zone, Severity.NONE);
    }

    private static List<ChartElement> plain(double... values) {
        final List<ChartElement> elements = new ArrayList<>();
        for (double value : values) {
            elements.add(element(value, Severity.NONE));
        }
        return elements;
    }

    /** Values 0..100 zoned by "warning above 10, error above {@code error}" */
    private static List<ChartElement> zeroToHundred(double error) {
        final List<ChartElement> elements = new ArrayList<>();
        for (int value = 0; value <= 100; value++) {
            final Severity zone = value > error ? Severity.ERROR : value > 10 ? Severity.WARNING : Severity.OK;
            elements.add(element(value, zone));
        }
        return elements;
    }

    // D-06: noise below the tolerance still gives one bar per whole value
    public void testNoiseBelowTheToleranceStillGivesUnitBins() {
        final Binning.Result result = Binning.of(plain(1, 2, 3.00000001), List.of(), false);

        assertTrue(result.integral());
        assertTrue(result.unitBins());
    }

    private static Binning.Bin binContaining(Binning.Result result, double value) {
        for (Binning.Bin bin : result.bins()) {
            if (value > bin.lower() && value <= bin.upper()) {
                return bin;
            }
        }
        throw new AssertionError("No bin for " + value);
    }

    public void testSmallIntegerRangeGivesOneBarPerValue() {
        final Binning.Result result = Binning.of(plain(1, 1, 3), List.of(), false);

        assertTrue(result.unitBins());
        assertTrue(result.integral());
        assertEquals(3, result.bins().size());
        assertEquals(List.of(2, 0, 1), result.bins().stream().map(Binning.Bin::total).toList());
        assertEquals(0.5, result.bins().get(0).lower(), 1e-12);
        assertEquals(1.5, result.bins().get(0).upper(), 1e-12);
        assertEquals(0.5, result.min(), 1e-12);
        assertEquals(3.5, result.max(), 1e-12);
    }

    public void testWideIntegerRangeUsesRoundWidthsAnchoredOnTheWarning() {
        final Binning.Result result = Binning.of(zeroToHundred(20), List.of(WARNING_ABOVE_10, ERROR_ABOVE_20), false);

        assertFalse(result.unitBins());
        assertEquals(20, result.bins().size());
        assertEquals(0.0, result.bins().get(0).lower(), 1e-12);
        assertEquals("with the 0, whose own bar would start at -5", 6, result.bins().get(0).total());
        assertEquals(100.0, result.max(), 1e-12);
        assertEquals(5, binContaining(result, 10).ok());
        assertEquals(5, binContaining(result, 11).warning());
        assertEquals(5, binContaining(result, 21).error());
        for (Binning.Bin bin : result.bins()) {
            final long zones = List.of(bin.ok(), bin.warning(), bin.error()).stream().filter(n -> n > 0).count();
            assertTrue("bin " + bin + " mixes zones", zones <= 1);
        }
    }

    public void testWideIntegerRangeAnchorsOnTheErrorLimitWhenThereIsNoWarning() {
        final Limit errorAbove23 = new Limit(Side.ABOVE, ThresholdLevel.ERROR, 23, Source.PROFILE);

        final Binning.Result result = Binning.of(zeroToHundred(23), List.of(errorAbove23), false);

        assertTrue(result.bins().stream().anyMatch(bin -> Math.abs(bin.upper() - 23.0) < 1e-9));
    }

    public void testBinCrossingALimitCountsEachZone() {
        final Limit errorAbove23 = new Limit(Side.ABOVE, ThresholdLevel.ERROR, 23, Source.PROFILE);

        final Binning.Bin bin = binContaining(
                Binning.of(zeroToHundred(23), List.of(WARNING_ABOVE_10, errorAbove23), false), 22);

        assertEquals(3, bin.warning());
        assertEquals(2, bin.error());
        assertEquals(5, bin.total());
    }

    public void testDecimalValuesUseRoundWidths() {
        final Binning.Result result = Binning.of(plain(0.0, 0.33, 0.5, 1.0), List.of(), false);

        assertFalse(result.integral());
        assertEquals(20, result.bins().size());
        assertEquals(0.0, result.bins().get(0).lower(), 1e-12);
        assertEquals(0.05, result.bins().get(0).upper(), 1e-12);
        assertEquals(4, result.bins().stream().mapToInt(Binning.Bin::total).sum());
        assertEquals(1, binContaining(result, 0.33).total());
        assertEquals(0.30, binContaining(result, 0.33).lower(), 1e-9);
    }

    public void testValueEqualToAnAboveLimitStaysInside() {
        final Binning.Result result = Binning.of(plain(2.5, 10.0, 10.5, 40.1), List.of(WARNING_ABOVE_10), false);

        final Binning.Bin inside = binContaining(result, 10.0);
        assertEquals(10.0, inside.upper(), 1e-12);
        assertEquals(1, inside.total());
        assertEquals(10.0, binContaining(result, 10.5).lower(), 1e-12);
    }

    public void testBelowLimitsCloseOnTheLeft() {
        final Limit warningBelow = new Limit(Side.BELOW, ThresholdLevel.WARNING, 0.3, Source.REFERENCE);

        final Binning.Result result = Binning.of(plain(0.2, 0.3, 0.35, 0.9), List.of(warningBelow), false);

        Binning.Bin atLimit = null;
        for (Binning.Bin bin : result.bins()) {
            if (Math.abs(bin.lower() - 0.3) < 1e-9) {
                atLimit = bin;
            }
        }
        assertNotNull(atLimit);
        assertEquals(1, atLimit.total());
        assertEquals(0.35, atLimit.upper(), 1e-9);
        assertEquals(4, result.bins().stream().mapToInt(Binning.Bin::total).sum());
    }

    public void testSingleDecimalValueGivesOneBar() {
        final Binning.Result result = Binning.of(plain(0.35, 0.35), List.of(), false);

        assertEquals(1, result.bins().size());
        assertEquals(2, result.bins().get(0).total());
    }

    public void testNegativeValues() {
        final Binning.Result result = Binning.of(plain(-3, -1, 2), List.of(), false);

        assertTrue(result.unitBins());
        assertEquals(6, result.bins().size());
        assertEquals(-3.5, result.bins().get(0).lower(), 1e-12);
    }

    // The bars follow the thresholds: with a warning above 31 and bars of 10, the first one is of (-9, 1], as if 18
    // classes had a negative complexity
    public void testNoBarStartsBelowZeroWhenNoValueDoes() {
        final Limit warning = new Limit(Side.ABOVE, ThresholdLevel.WARNING, 31, Source.REFERENCE);
        final Binning.Result small = Binning.of(plain(0, 1, 1, 2, 5, 184), List.of(warning), false);
        assertEquals("too little is left of the bar: it goes with the next one", 0.0, small.min(), 1e-12);
        assertEquals(11.0, small.bins().get(0).upper(), 1e-12);
        assertEquals(5, small.bins().get(0).total());
        assertEquals(6, small.bins().stream().mapToInt(Binning.Bin::total).sum());

        final Limit further = new Limit(Side.ABOVE, ThresholdLevel.WARNING, 38, Source.REFERENCE);
        final Binning.Result cut = Binning.of(plain(0, 1, 1, 2, 12, 184), List.of(further), false);
        assertEquals("most of the bar is left", 0.0, cut.min(), 1e-12);
        assertEquals(8.0, cut.bins().get(0).upper(), 1e-12);
        assertEquals(4, cut.bins().get(0).total());

        final Binning.Result negative = Binning.of(plain(-3, 0, 2, 184), List.of(warning), false);
        assertEquals("a negative value has its bar", -9.0, negative.min(), 1e-12);
    }

    public void testNoValues() {
        final ChartElement missing = new ChartElement("x", null, 3.0, Severity.NONE, Severity.OK);

        assertTrue(Binning.of(List.of(missing), List.of(), false).bins().isEmpty());
    }

    public void testZonesAreCounted() {
        final Binning.Result result = Binning.of(List.of(element(1, Severity.OK), element(1, Severity.WARNING),
                element(1, Severity.ERROR), element(1, Severity.NONE)), List.of(), false);

        final Binning.Bin bin = result.bins().get(0);
        assertEquals(1, bin.count(Severity.OK));
        assertEquals(1, bin.count(Severity.WARNING));
        assertEquals(1, bin.count(Severity.ERROR));
        assertEquals(1, bin.count(Severity.NONE));
    }

    public void testLinePositions() {
        final Binning.Result unit = Binning.of(plain(1, 5), List.of(), false);
        final Binning.Result wide = Binning.of(plain(0, 100), List.of(), false);
        final Limit belowThree = new Limit(Side.BELOW, ThresholdLevel.WARNING, 3, Source.REFERENCE);
        final Limit aboveThreePointOne = new Limit(Side.ABOVE, ThresholdLevel.WARNING, 3.1, Source.PROFILE);

        assertEquals(10.5, Binning.linePosition(WARNING_ABOVE_10, unit), 1e-12);
        assertEquals(2.5, Binning.linePosition(belowThree, unit), 1e-12);
        assertEquals(3.5, Binning.linePosition(aboveThreePointOne, unit), 1e-12);
        assertEquals(10.0, Binning.linePosition(WARNING_ABOVE_10, wide), 1e-12);
    }

    public void testRatioOfZerosAndOnesUsesPercentBars() {
        final Binning.Result result = Binning.of(plain(0, 0, 1), List.of(), true);

        assertFalse(result.unitBins());
        assertFalse(result.integral());
        assertEquals(20, result.bins().size());
        assertEquals(0.0, result.bins().get(0).lower(), 1e-9);
        assertEquals(0.05, result.bins().get(0).upper(), 1e-9);
        assertEquals(2, result.bins().get(0).total());
        assertEquals(0.95, result.bins().get(19).lower(), 1e-9);
        assertEquals(1.0, result.bins().get(19).upper(), 1e-9);
        assertEquals(1, result.bins().get(19).total());
        assertEquals(3, result.bins().stream().mapToInt(Binning.Bin::total).sum());
        assertTrue(Binning.of(plain(0, 0, 1), List.of(), false).unitBins());
    }

    public void testRatioBelowLimitIsDrawnOnTheLimit() {
        final Limit warningBelow = new Limit(Side.BELOW, ThresholdLevel.WARNING, 0.8, Source.PROFILE);

        final Binning.Result result = Binning.of(List.of(element(0, Severity.WARNING),
                element(0, Severity.WARNING), element(1, Severity.OK)), List.of(warningBelow), true);

        assertEquals(21, result.bins().size());
        assertEquals(0.0, result.bins().get(0).lower(), 1e-9);
        assertEquals(0.05, result.bins().get(0).upper(), 1e-9);
        assertEquals(2, result.bins().get(0).count(Severity.WARNING));
        assertEquals(1.0, result.bins().get(20).lower(), 1e-9);
        assertEquals(1.05, result.bins().get(20).upper(), 1e-9);
        assertEquals(1, result.bins().get(20).count(Severity.OK));
        assertEquals(0.8, Binning.linePosition(warningBelow, result), 1e-9);
    }

    public void testRatioWithEveryValueZeroGivesOneNarrowBar() {
        final Binning.Result result = Binning.of(plain(0, 0), List.of(), true);

        assertEquals(1, result.bins().size());
        assertEquals(0.0, result.bins().get(0).lower(), 1e-9);
        assertEquals(0.05, result.bins().get(0).upper(), 1e-9);
        assertEquals(2, result.bins().get(0).total());
    }
}
