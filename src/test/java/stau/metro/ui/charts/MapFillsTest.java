package stau.metro.ui.charts;

import junit.framework.TestCase;
import stau.metro.thresholds.Severity;
import stau.metro.ui.results.ChartElement;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;

public class MapFillsTest extends TestCase {

    private static ChartElement el(String name, Double value, Severity zone) {
        return new ChartElement(name, value, null, zone, Severity.NONE);
    }

    public void testQuintilesByRank() {
        assertArrayEquals(new int[]{0, 0, 1, 1, 2, 2, 3, 3, 4, 4},
                MapFills.quintiles(new double[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10}));
    }

    public void testOneOutlierDoesNotFlattenTheRest() {
        assertArrayEquals(new int[]{0, 1, 2, 3, 4}, MapFills.quintiles(new double[]{1, 2, 3, 4, 1000}));
    }

    public void testTiesShareATone() {
        assertArrayEquals(new int[]{0, 0, 0, 0, 4}, MapFills.quintiles(new double[]{1, 1, 1, 1, 9}));
        assertArrayEquals(new int[]{0, 0, 0, 0, 0, 0, 0, 0, 4, 4},
                MapFills.quintiles(new double[]{0, 0, 0, 0, 0, 0, 0, 0, 5, 7}));
    }

    public void testFewerThanFiveValues() {
        assertArrayEquals(new int[]{0, 2}, MapFills.quintiles(new double[]{3, 7}));
        assertArrayEquals(new int[]{0}, MapFills.quintiles(new double[]{5}));
        assertArrayEquals(new int[]{0, 0, 0}, MapFills.quintiles(new double[]{2, 2, 2}));
        assertEquals(0, MapFills.quintiles(new double[0]).length);
    }

    public void testZonesWithThresholds() {
        final Map<String, MapFill> fills = MapFills.of(List.of(el("a", 4.0, Severity.OK),
                el("b", 12.0, Severity.WARNING), el("c", 23.0, Severity.ERROR), el("d", null, Severity.NONE)), true);
        assertEquals(Map.of("a", MapFill.INSIDE, "b", MapFill.WARNING, "c", MapFill.ERROR, "d", MapFill.NO_VALUE),
                fills);
    }

    public void testQuintilesWithoutThresholdsSkipTheElementsWithoutValue() {
        final Map<String, MapFill> fills = MapFills.of(List.of(el("a", 1.0, Severity.NONE),
                el("b", null, Severity.NONE), el("c", 9.0, Severity.NONE)), false);
        assertEquals(Map.of("a", MapFill.Q1, "b", MapFill.NO_VALUE, "c", MapFill.Q3), fills);
    }
}
