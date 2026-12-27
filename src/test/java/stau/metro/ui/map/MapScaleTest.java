package stau.metro.ui.map;

import junit.framework.TestCase;
import stau.metro.core.MetricLevel;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;

public class MapScaleTest extends TestCase {

    private static int[] steps(double... values) {
        final double[] sorted = values.clone();
        Arrays.sort(sorted);
        final Map<Double, Integer> steps = MapScale.steps(sorted);
        return Arrays.stream(values).mapToInt(steps::get).toArray();
    }

    private static MapElement element(String name) {
        return new MapElement(MetricLevel.CLASS, name);
    }

    private static MapScale scale(Map<MapElement, Double> values) {
        return MapScale.of(values, value -> Double.isInfinite(value) ? "∞" : Integer.toString((int) value));
    }

    public void testEachStepHasAboutAFifth() {
        assertArrayEquals(new int[]{0, 0, 1, 1, 2, 2, 3, 3, 4, 4}, steps(1, 2, 3, 4, 5, 6, 7, 8, 9, 10));
    }

    public void testOneValueFarFromTheRestDoesNotFlattenThem() {
        assertArrayEquals(new int[]{0, 1, 2, 3, 4}, steps(1, 2, 3, 4, 1000));
    }

    public void testEqualValuesShareAStep() {
        assertArrayEquals(new int[]{0, 0, 0, 0, 4}, steps(1, 1, 1, 1, 9));
        assertArrayEquals(new int[]{0, 0, 0}, steps(2, 2, 2));
    }

    // The ends of the legend say the lowest value and the highest one, so the ends of the colors are theirs
    public void testTheEndsAreTheLowestAndTheHighest() {
        assertArrayEquals(new int[]{0, 4}, steps(3, 7));
        assertArrayEquals(new int[]{0, 0, 0, 0, 0, 0, 0, 0, 4, 4}, steps(0, 0, 0, 0, 0, 0, 0, 0, 7, 7));
        assertArrayEquals(new int[]{0}, steps(5));
    }

    // As the commits of the files, most of which nobody has changed
    public void testAValueOfMostElementsLeavesTheOtherStepsForTheRest() {
        final double[] values = new double[108];
        for (int i = 0; i < 8; i++) {
            values[100 + i] = i + 1;
        }
        final int[] steps = steps(values);
        assertEquals(0, steps[0]);
        assertArrayEquals(new int[]{1, 1, 2, 2, 3, 3, 4, 4}, Arrays.copyOfRange(steps, 100, 108));
    }

    public void testAHighestValueOfMostElementsIsAlone() {
        final double[] values = new double[104];
        Arrays.fill(values, 100);
        values[0] = 1;
        values[1] = 2;
        values[2] = 3;
        assertArrayEquals(new int[]{0, 1, 3, 4}, Arrays.copyOf(steps(values), 4));
    }

    public void testUpToFiveValuesHaveAStepEach() {
        assertArrayEquals(new int[]{0, 2, 4}, steps(1, 2, 3));
        assertArrayEquals(new int[]{0, 0, 0, 0, 0, 0, 1, 2, 3, 4}, steps(0, 0, 0, 0, 0, 0, 1, 2, 3, 4));
    }

    public void testZeroAndMinusZeroAreTheSameValue() {
        final MapLegend.Scale legend = scale(Map.of(element("a"), 0.0, element("b"), -0.0)).legend();
        assertNotNull(legend);
        assertEquals(1, legend.steps().size());
    }

    public void testTheFillsAndTheLegend() {
        final Map<MapElement, Double> values = new HashMap<>();
        values.put(element("a"), 3.0);
        values.put(element("b"), 7.0);
        values.put(element("c"), 3.0);
        values.put(element("none"), null);
        final MapScale scale = scale(values);
        assertEquals(Map.of(element("a"), MapFill.STEP_1, element("b"), MapFill.STEP_5, element("c"), MapFill.STEP_1,
                element("none"), MapFill.NO_VALUE), scale.fills());
        final MapLegend.Scale legend = scale.legend();
        assertNotNull(legend);
        assertEquals("3", legend.low());
        assertEquals("7", legend.high());
        assertEquals(List.of(new MapLegend.Entry(MapFill.STEP_1, "", "3"),
                        new MapLegend.Entry(MapFill.STEP_5, "", "7")),
                legend.steps());
    }

    public void testOnlyOneValueHasOneColorAndNoHighEnd() {
        final MapLegend.Scale legend = scale(Map.of(element("a"), 2.0, element("b"), 2.0)).legend();
        assertNotNull(legend);
        assertEquals("2", legend.low());
        assertEquals("", legend.high());
        assertEquals(1, legend.steps().size());
    }

    public void testAnInfiniteValueIsTheHighest() {
        final MapScale scale = scale(Map.of(element("a"), 2.0, element("b"), Double.POSITIVE_INFINITY));
        assertEquals(MapFill.STEP_5, scale.fills().get(element("b")));
        assertNotNull(scale.legend());
        assertEquals("∞", scale.legend().high());
    }

    public void testWithoutValuesThereIsNoLegend() {
        final Map<MapElement, Double> values = new HashMap<>();
        values.put(element("a"), null);
        assertNull(scale(values).legend());
    }
}
