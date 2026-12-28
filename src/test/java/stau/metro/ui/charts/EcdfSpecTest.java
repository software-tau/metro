package stau.metro.ui.charts;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.catalog.Direction;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartElement;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static stau.metro.testutil.Languages.english;
import static stau.metro.ui.charts.SpecLookup.scale;

@SuppressWarnings("unchecked")
public class EcdfSpecTest extends BasePlatformTestCase {

    private static ChartData data(stau.metro.core.Metric metric, List<Limit> limits, double... values) {
        final List<ChartElement> elements = new ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            elements.add(new ChartElement("e" + i, values[i], null, Severity.NONE, Severity.NONE));
        }
        return new ChartData(metric, Direction.HIGHER_IS_WORSE, limits, false, elements);
    }

    private static Map<String, Object> build(ChartData data) {
        return EcdfSpec.build(data, Ecdf.of(data.elements()));
    }

    private static Map<String, Object> layer(Map<String, Object> spec, String geom) {
        for (Object layer : (List<Object>) spec.get("layers")) {
            if (geom.equals(((Map<String, Object>) layer).get("geom"))) {
                return (Map<String, Object>) layer;
            }
        }
        throw new AssertionError("No layer " + geom);
    }

    private static List<Object> labels(Map<String, Object> spec) {
        final List<Object> labels = new ArrayList<>();
        for (Object layer : (List<Object>) spec.get("layers")) {
            final Object label = ((Map<String, Object>) layer).get("label");
            if (label != null) {
                labels.add(label);
            }
        }
        return labels;
    }

    // D-06: values that differ from whole numbers by floating point noise are whole for the cumulative axis, as
    // they are for the histogram
    public void testNoiseBelowTheToleranceStillMakesTheAxisIntegral() {
        final Map<String, Object> exact = english(() -> build(data(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                List.of(), 1, 2, 3)));
        final Map<String, Object> noisy = english(() -> build(data(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                List.of(), 1, 2, 3.00000001)));

        assertEquals(scale(exact, "x").get("breaks"), scale(noisy, "x").get("breaks"));
    }

    public void testRatioOfZerosAndOnesHasPercentTicks() {
        final Map<String, Object> spec = english(() -> build(data(ClassMetrics.PERCENT_METHODS_JAVADOCED,
                List.of(), 0, 0, 1)));

        assertEquals(List.of("0%", "20%", "40%", "60%", "80%", "100%"), scale(spec, "x").get("labels"));
        assertNull(scale(spec, "x").get("limits"));
    }

    public void testConstantSeriesHasTwoTicksAndAFixedRange() {
        final Map<String, Object> spec = english(() -> build(data(MethodMetrics.CYCLOMATIC_COMPLEXITY, List.of(),
                5, 5, 5)));

        final Map<String, Object> x = scale(spec, "x");
        assertEquals(List.of(5.0, 6.0), x.get("breaks"));
        assertEquals(List.of("5", "6"), x.get("labels"));
        assertEquals(List.of(5.0, 6.0), x.get("limits"));
        assertNull(PlotRenderer.validate(spec));
    }

    public void testConstantRatioSpansAHundredPoints() {
        final Map<String, Object> spec = english(() -> build(data(ClassMetrics.PERCENT_METHODS_JAVADOCED,
                List.of(), 0, 0, 0)));

        final Map<String, Object> x = scale(spec, "x");
        assertEquals(List.of("0%", "20%", "40%", "60%", "80%", "100%"), x.get("labels"));
        assertEquals(List.of(0.0, 1.0), x.get("limits"));
    }

    public void testStepsWithTooltips() {
        final Map<String, Object> spec = english(() -> build(data(MethodMetrics.CYCLOMATIC_COMPLEXITY, List.of(),
                1, 2, 2, 4)));

        final Map<String, Object> step = layer(spec, "step");
        final Map<String, Object> columns = (Map<String, Object>) step.get("data");
        assertEquals(List.of(1.0, 1.0, 2.0, 4.0), columns.get("x"));
        assertEquals(List.of(0.0, 25.0, 75.0, 100.0), columns.get("y"));
        assertEquals("75% have ≤ 2", ((List<Object>) columns.get("tip")).get(2));
        assertEquals("hv", step.get("direction"));
    }

    public void testSingleDistinctValueStepsFromZero() {
        final Map<String, Object> spec = english(() -> build(data(MethodMetrics.CYCLOMATIC_COMPLEXITY, List.of(),
                5, 5, 5)));

        final Map<String, Object> step = layer(spec, "step");
        final Map<String, Object> columns = (Map<String, Object>) step.get("data");
        assertEquals(List.of(5.0, 5.0), columns.get("x"));
        assertEquals(List.of(0.0, 100.0), columns.get("y"));
        assertNull(PlotRenderer.validate(spec));
    }

    public void testLimitNearTheRightEdgeIsNotClipped() {
        final Limit warning = new Limit(Side.ABOVE, ThresholdLevel.WARNING, 0.7, Source.REFERENCE);
        final ChartData data = data(ClassMetrics.PERCENT_METHODS_JAVADOCED, List.of(warning), 0.1, 0.3, 0.5, 0.6);

        final Map<String, Object> spec = english(() -> build(data));

        assertEquals("right", layer(spec, "text").get("hjust"));
    }

    public void testLimitLabelsGiveThePercentage() {
        final Limit warning = new Limit(Side.ABOVE, ThresholdLevel.WARNING, 7, Source.REFERENCE);
        final ChartData data = data(MethodMetrics.CYCLOMATIC_COMPLEXITY, List.of(warning), 1, 2, 3, 4, 5, 6, 7, 8, 9, 10);

        assertEquals(7.0, layer(english(() -> build(data)), "segment").get("x"));
        assertTrue(labels(english(() -> build(data))).contains("Warning: 70% ≤ 7"));
        assertTrue(labels(StauLocale.withOverride(StauLocale.SPANISH, () -> build(data))).contains("Aviso: el 70\u00A0% ≤ 7"));
    }

    // As the other charts give it: the default digits would round it
    public void testALimitLabelHasEveryDigitOfTheLimit() {
        final Limit ratio = new Limit(Side.ABOVE, ThresholdLevel.WARNING, 0.1225, Source.PROFILE);
        final Limit number = new Limit(Side.ABOVE, ThresholdLevel.WARNING, 2.125, Source.PROFILE);

        assertTrue(labels(english(() -> build(data(ClassMetrics.PERCENT_METHODS_JAVADOCED, List.of(ratio),
                0.1, 0.2)))).contains("Warning: 50% ≤ 12.25%"));
        assertTrue(labels(english(() -> build(data(MethodMetrics.CYCLOMATIC_COMPLEXITY, List.of(number),
                1, 5)))).contains("Warning: 50% ≤ 2.125"));
    }

    // 2499 of 2500 are 99.96%, and 1 is 0.04%: neither all nor none
    public void testAShareIsAllOrNoneOnlyWhenItIs() {
        final double[] values = new double[2500];
        Arrays.fill(values, 5);
        values[0] = 1;
        values[2499] = 30;
        final ChartData data = data(MethodMetrics.CYCLOMATIC_COMPLEXITY, List.of(
                new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10, Source.REFERENCE),
                new Limit(Side.ABOVE, ThresholdLevel.ERROR, 30, Source.REFERENCE),
                new Limit(Side.BELOW, ThresholdLevel.WARNING, 2, Source.PROFILE),
                new Limit(Side.BELOW, ThresholdLevel.ERROR, 1, Source.PROFILE)), values);

        final Map<String, Object> spec = english(() -> build(data));

        assertEquals(Set.of("Warning: 99.9% ≤ 10", "Error: 100% ≤ 30", "Warning: 0.1% < 2", "Error: 0% < 1"),
                new HashSet<>(labels(spec)));
        assertEquals(List.of("0.1% have ≤ 1", "0.1% have ≤ 1", "99.9% have ≤ 5", "100% have ≤ 30"),
                ((Map<String, Object>) layer(spec, "step").get("data")).get("tip"));
    }

    // G-11: with four limits the labels stay inside the scale (0 to 100) and apart from each other
    public void testFourLimitLabelsStayInsideTheScaleWithoutOverlapping() {
        final List<Limit> limits = List.of(
                new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10, Source.REFERENCE),
                new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE),
                new Limit(Side.BELOW, ThresholdLevel.WARNING, 5, Source.PROFILE),
                new Limit(Side.BELOW, ThresholdLevel.ERROR, 2, Source.PROFILE));
        final ChartData data = data(MethodMetrics.CYCLOMATIC_COMPLEXITY, limits, 1, 3, 6, 12, 25);

        final Map<String, Object> spec = english(() -> build(data));

        final List<Double> ys = new ArrayList<>();
        for (Object layer : (List<Object>) spec.get("layers")) {
            final Map<String, Object> map = (Map<String, Object>) layer;
            if ("text".equals(map.get("geom"))) {
                ys.add((Double) map.get("y"));
            }
        }
        assertEquals(4, ys.size());
        for (int i = 0; i < ys.size(); i++) {
            assertTrue("label " + i + " at " + ys.get(i), ys.get(i) >= 8 && ys.get(i) <= 100);
            if (i > 0) {
                assertTrue(ys.toString(), ys.get(i - 1) - ys.get(i) >= 8);
            }
        }
    }

    public void testOneLimitLabelKeepsItsPlace() {
        final Limit warning = new Limit(Side.ABOVE, ThresholdLevel.WARNING, 7, Source.REFERENCE);
        final Map<String, Object> spec = english(() -> build(data(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                List.of(warning), 1, 2, 3, 4, 5, 6, 7, 8, 9, 10)));

        assertEquals(20.0, layer(spec, "text").get("y"));
    }

    public void testBelowLimitOfARatio() {
        final Limit below = new Limit(Side.BELOW, ThresholdLevel.WARNING, 0.3, Source.REFERENCE);
        final ChartData data = data(ClassMetrics.PERCENT_METHODS_JAVADOCED, List.of(below), 0.1, 0.2, 0.3, 0.4);

        assertTrue(labels(english(() -> build(data))).contains("Warning: 50% < 30%"));
    }

    public void testBreaksAreDoublesAndTheSpecCanBeDrawn() {
        final Map<String, Object> spec = english(() -> build(data(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                List.of(new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE)), 1, 5, 12, 25, 40)));

        for (Object scale : (List<Object>) spec.get("scales")) {
            for (Object value : (List<Object>) ((Map<String, Object>) scale).get("breaks")) {
                assertTrue("break " + value, value instanceof Double);
            }
        }
        assertNull(PlotRenderer.validate(spec));
    }

    // MTR-61: a limit far from the data does not stretch the axis; its label sits at the edge with an arrow
    public void testFarLimitDoesNotStretchTheAxisAndIsLabelledAtTheEdge() {
        final Limit error = new Limit(Side.ABOVE, ThresholdLevel.ERROR, 1000, Source.REFERENCE);
        final Map<String, Object> spec = english(() -> build(data(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                List.of(error), 1, 5, 12, 25, 40)));

        final List<Object> breaks = (List<Object>) scale(spec, "x").get("breaks");
        assertTrue(breaks.toString(), (Double) breaks.get(breaks.size() - 1) <= 40);
        for (Object layer : (List<Object>) spec.get("layers")) {
            assertFalse("segment".equals(((Map<String, Object>) layer).get("geom")));
        }
        final Map<String, Object> text = layer(spec, "text");
        assertEquals(40.0, text.get("x"));
        assertEquals("right", text.get("hjust"));
        assertEquals("Error: 100% ≤ 1,000 →", text.get("label"));
        assertNull(PlotRenderer.validate(spec));
    }

    public void testLimitInsideTheRangeIsDrawnAsBefore() {
        final Limit warning = new Limit(Side.ABOVE, ThresholdLevel.WARNING, 12, Source.REFERENCE);
        final Map<String, Object> spec = english(() -> build(data(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                List.of(warning), 1, 5, 12, 25, 40)));

        assertEquals(12.0, layer(spec, "segment").get("x"));
    }
}
