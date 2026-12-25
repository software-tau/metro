package stau.metro.ui.charts;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.catalog.Direction;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.core.MetricDefinition;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartElement;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;
import static stau.metro.ui.charts.SpecLookup.scale;

@SuppressWarnings("unchecked")
public class ValueScaleTest extends BasePlatformTestCase {

    private static final List<Limit> LOC_LIMITS = List.of(
            new Limit(Side.ABOVE, ThresholdLevel.WARNING, 99, Source.REFERENCE),
            new Limit(Side.ABOVE, ThresholdLevel.ERROR, 999, Source.REFERENCE));

    private static ChartData data(Metric metric, List<Limit> limits, Double... values) {
        final List<ChartElement> elements = new ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            elements.add(new ChartElement("e" + i, values[i], null,
                    values[i] == null ? Severity.NONE : Severity.OK, Severity.NONE));
        }
        return new ChartData(metric, Direction.HIGHER_IS_WORSE, limits, false, elements);
    }

    private static ChartData lines(Double... values) {
        return data(MethodMetrics.LINES_OF_CODE, LOC_LIMITS, values);
    }

    public void testZeroHasAPlaceAndTheScaleKeepsTheOrder() {
        final ValueScale log = ValueScale.LOG;

        assertEquals(0.0, log.position(0), 0);
        assertEquals(1.0, log.position(9), 1e-12);
        assertEquals(2.0, log.position(99), 1e-12);
        assertTrue(log.position(1) < log.position(2));
        assertEquals(41.0, log.value(log.position(41)), 1e-9);
        assertEquals(0.0, log.value(0.0), 0);
    }

    public void testTheLinearScaleChangesNothing() {
        final ChartData data = lines(1.0, 50.0);

        assertEquals(7.5, ValueScale.LINEAR.position(7.5), 0);
        assertEquals(7.5, ValueScale.LINEAR.value(7.5), 0);
        assertSame(data, ValueScale.LINEAR.apply(data));
    }

    public void testTheDataOnTheLogScaleKeepZonesNamesAndMissingValues() {
        final ChartData data = lines(0.0, 9.0, null, 99.0);

        final ChartData on = ValueScale.LOG.apply(data);

        assertEquals(4, on.elements().size());
        assertEquals(0.0, on.elements().get(0).current(), 0);
        assertEquals(1.0, on.elements().get(1).current(), 1e-12);
        assertNull(on.elements().get(2).current());
        assertEquals("e3", on.elements().get(3).name());
        assertEquals(Severity.OK, on.elements().get(3).currentZone());
        assertEquals(2.0, on.limits().get(0).value(), 1e-3);       // 99 → 2
        assertEquals(Side.ABOVE, on.limits().get(0).side());
        assertEquals(data.metric(), on.metric());
    }

    public void testOnlyNonNegativeCountsAllowTheLogScale() {
        assertTrue(ValueScale.applicable(lines(0.0, 5.0)));
        assertFalse(ValueScale.applicable(lines()));
        assertFalse(ValueScale.applicable(lines(null, null)));
        assertFalse(ValueScale.applicable(lines(-1.0, 5.0)));
        assertFalse(ValueScale.applicable(data(ratio(), List.of(), 0.1, 0.5)));
        assertSame(ValueScale.LINEAR, ValueScale.of(true, lines(-1.0, 5.0)));
        assertSame(ValueScale.LINEAR, ValueScale.of(false, lines(1.0, 5.0)));
        assertSame(ValueScale.LOG, ValueScale.of(true, lines(1.0, 5.0)));
    }

    private static Metric ratio() {
        return MetricDefinition.define("Id", MetricLevel.METHOD, Aggregation.RATIO, m -> null);
    }

    public void testTheLogAxisSaysWhatItIs() {
        english(() -> {
            assertEquals("Lines of Code (LOC) · log(1 + x)", ValueScale.LOG.axisTitle(MethodMetrics.LINES_OF_CODE));
            assertEquals("Lines of Code (LOC)", ValueScale.LINEAR.axisTitle(MethodMetrics.LINES_OF_CODE));
        });
        spanish(() -> assertTrue(ValueScale.LOG.axisTitle(MethodMetrics.LINES_OF_CODE).endsWith(" · log(1 + x)")));
    }

    public void testTheLogTicksAreRoundValuesAtTheirPositions() {
        english(() -> {
            final AxisTicks.Ticks ticks = ValueScale.LOG.ticks(0, ValueScale.LOG.position(1000), 12, true, false);

            assertEquals(ticks.values().size(), ticks.labels().size());
            assertEquals("0", ticks.labels().get(0));
            assertEquals(0.0, ticks.values().get(0), 0);
            assertTrue(ticks.labels().toString(), ticks.labels().containsAll(List.of("1", "10", "100", "1,000")));
            for (int i = 0; i < ticks.values().size(); i++) {
                final double value = Double.parseDouble(ticks.labels().get(i).replace(",", ""));
                assertEquals(ticks.labels().get(i), Math.log10(1 + value), ticks.values().get(i), 1e-12);
                if (i > 0) {
                    assertTrue(ticks.values().get(i) > ticks.values().get(i - 1));
                }
            }
        });
    }

    public void testTooManyLogTicksAreReducedToThePowersOfTen() {
        english(() -> {
            final AxisTicks.Ticks ticks = ValueScale.LOG.ticks(0, ValueScale.LOG.position(1000), 5, true, false);

            assertEquals(List.of("0", "1", "10", "100", "1,000"), ticks.labels());
        });
    }

    public void testWholeDataHaveNoTicksBetweenWholeNumbers() {
        english(() -> {
            final AxisTicks.Ticks ticks = ValueScale.LOG.ticks(0, ValueScale.LOG.position(100), 8, true, false);

            assertFalse(ticks.labels().toString(), ticks.labels().stream().anyMatch(label -> label.contains(".")));
        });
    }

    public void testFractionalDataHaveTicksBelowOne() {
        english(() -> {
            final AxisTicks.Ticks ticks = ValueScale.LOG.ticks(0, ValueScale.LOG.position(2.3), 8, false, false);

            assertEquals("0", ticks.labels().get(0));
            assertTrue(ticks.labels().toString(), ticks.labels().contains("0.1"));
            assertTrue(ticks.labels().toString(), ticks.labels().size() <= 8);
        });
    }

    public void testAVeryWideRangeKeepsToTheTarget() {
        final AxisTicks.Ticks ticks = ValueScale.LOG.ticks(0, ValueScale.LOG.position(1e12), 6, true, false);

        assertTrue(ticks.values().size() <= 6);
        assertFalse(ticks.values().isEmpty());
        assertEquals(ticks.values().size(), ticks.labels().size());
    }

    public void testANarrowRangeStillHasTicks() {
        english(() -> {
            final AxisTicks.Ticks ticks =
                    ValueScale.LOG.ticks(ValueScale.LOG.position(3), ValueScale.LOG.position(4), 8, true, false);

            assertEquals(List.of("3", "4"), ticks.labels());
        });
    }

    public void testTheLinearTicksAreThoseOfAxisTicks() {
        assertEquals(AxisTicks.of(0, 100, 8, true, false), ValueScale.LINEAR.ticks(0, 100, 8, true, false));
    }

    // The histogram on a log scale: bars of equal width on the axis, the limits at their positions, labels in values
    public void testTheHistogramIsBuiltOnThePositions() {
        final ChartData data = lines(0.0, 1.0, 2.0, 3.0, 5.0, 8.0, 40.0, 120.0, 400.0, 1500.0, 900.0, 7.0);
        final ChartData on = ValueScale.LOG.apply(data);
        final Binning.Result bins = Binning.of(on.elements(), on.limits(), data.isRatio(), true);

        final Map<String, Object> spec = english(() -> HistogramSpec.build(data, bins, ValueScale.LOG));

        assertFalse(bins.unitBins());
        assertEquals(data.valued().size(), bins.bins().stream().mapToInt(Binning.Bin::total).sum());
        final Map<String, Object> x = scale(spec, "x");
        assertEquals("Lines of Code (LOC) · log(1 + x)", x.get("name"));
        final List<Double> breaks = (List<Double>) x.get("breaks");
        assertEquals(0.0, breaks.get(0), 0);
        assertTrue(breaks.get(breaks.size() - 1) <= bins.max() + 1e-9);
        final List<String> labels = (List<String>) x.get("labels");
        assertEquals("0", labels.get(0));
        assertTrue(labels.toString(), labels.contains("100"));
        final List<Object> vlines = new ArrayList<>();
        for (Object layer : (List<Object>) spec.get("layers")) {
            if ("segment".equals(((Map<String, Object>) layer).get("geom"))) {
                vlines.add(((Map<String, Object>) layer).get("x"));
            }
        }
        // The rows of the labels decide the order of the lines (MTR-7), not their values
        assertEquals(List.of(Math.log10(100.0), Math.log10(1000.0)), vlines.stream().map(Double.class::cast).sorted()
                .toList());
    }

    public void testTheTooltipRangesOfTheLogBarsAreValues() {
        final ChartData data = lines(0.0, 1.0, 9.0, 99.0);
        final ChartData on = ValueScale.LOG.apply(data);
        final Binning.Result bins = Binning.of(on.elements(), on.limits(), data.isRatio(), true);

        final Map<String, Object> spec = english(() -> HistogramSpec.build(data, bins, ValueScale.LOG));

        final Map<String, Object> rects = (Map<String, Object>) ((List<Object>) spec.get("layers")).get(0);
        final List<Object> tips = (List<Object>) ((Map<String, Object>) rects.get("data")).get("tip");
        final String first = (String) tips.get(0);
        final String last = (String) tips.get(tips.size() - 1);
        for (Object tip : tips) {
            assertFalse("no element has 2.6 lines: " + tip, tip.toString().contains("."));
        }
        assertTrue(first, first.startsWith("0:"));          // the bar of the zeros: only 0 is in it
        assertTrue(last, last.contains("–99:"));            // to the real maximum
    }

    private static List<String> ticksOnTheLogScale(boolean histogram, ChartData data) {
        final ChartData on = ValueScale.LOG.apply(data);
        final Map<String, Object> spec = english(() -> histogram
                ? HistogramSpec.build(data, Binning.of(on.elements(), on.limits(), data.isRatio(), true),
                ValueScale.LOG)
                : EcdfSpec.build(data, Ecdf.of(on.elements()), ValueScale.LOG));
        return (List<String>) scale(spec, "x").get("labels");
    }

    // The positions of whole numbers are not whole: the ticks follow the values
    public void testTheLogTicksOfCountsAreWholeNumbers() {
        for (boolean histogram : new boolean[]{true, false}) {
            assertEquals(List.of("0", "1", "2", "5", "10", "20", "50", "100"),
                    ticksOnTheLogScale(histogram, lines(0.0, 3.0, 40.0, 100.0)));
            assertEquals(List.of("0", "1", "2", "5"), ticksOnTheLogScale(histogram, lines(0.0, 1.0, 3.0, 5.0)));
            // no round value in the range
            final List<String> narrow = ticksOnTheLogScale(histogram, lines(30.0, 31.0, 33.0, 34.0));
            assertTrue(narrow.toString(), narrow.stream().allMatch(label -> label.matches("[0-9]+")));
            // values that are not whole keep the ticks between whole numbers
            assertTrue(ticksOnTheLogScale(histogram, lines(0.0, 0.5, 3.0, 5.0)).contains("0.5"));
        }
    }

    public void testAllZerosStillMakeAHistogram() {
        final ChartData data = lines(0.0, 0.0, 0.0);
        final ChartData on = ValueScale.LOG.apply(data);
        final Binning.Result bins = Binning.of(on.elements(), on.limits(), data.isRatio(), true);

        final Map<String, Object> spec = english(() -> HistogramSpec.build(data, bins, ValueScale.LOG));

        assertEquals(3, bins.bins().stream().mapToInt(Binning.Bin::total).sum());
        assertNull(PlotRenderer.validate(spec));
    }

    public void testTheHistogramOnTheLogScaleCanBeDrawn() {
        final ChartData data = lines(0.0, 1.0, 2.0, 3.0, 5.0, 8.0, 40.0, 120.0, 400.0, 1500.0);
        final ChartData on = ValueScale.LOG.apply(data);
        final Binning.Result bins = Binning.of(on.elements(), on.limits(), data.isRatio(), true);

        assertNull(PlotRenderer.validate(HistogramSpec.build(data, bins, ValueScale.LOG)));
    }

    // The cumulative distribution on a log scale: the same shares, the steps at the positions of the values
    public void testTheCumulativeChartIsBuiltOnThePositions() {
        final ChartData data = lines(0.0, 9.0, 99.0, 99.0);
        final Ecdf ecdf = Ecdf.of(ValueScale.LOG.apply(data).elements());

        final Map<String, Object> spec = english(() -> EcdfSpec.build(data, ecdf, ValueScale.LOG));

        final Map<String, Object> step = (Map<String, Object>) ((List<Object>) spec.get("layers")).get(0);
        final Map<String, Object> columns = (Map<String, Object>) step.get("data");
        assertEquals(List.of(0.0, 0.0, 1.0, 2.0), ((List<Double>) columns.get("x")).stream()
                .map(value -> Math.rint(value * 1e6) / 1e6).toList());
        assertEquals(List.of(0.0, 25.0, 50.0, 100.0), columns.get("y"));
        assertEquals("25% have ≤ 0", ((List<Object>) columns.get("tip")).get(1).toString().replace("Methods ", ""));
        assertEquals("Lines of Code (LOC) · log(1 + x)", scale(spec, "x").get("name"));
        assertNull(PlotRenderer.validate(spec));
    }

    public void testTheLimitLabelsOfTheCumulativeChartKeepTheValuesAndTheShare() {
        final ChartData data = lines(0.0, 9.0, 99.0, 150.0);
        final Ecdf ecdf = Ecdf.of(ValueScale.LOG.apply(data).elements());

        final Map<String, Object> spec = english(() -> EcdfSpec.build(data, ecdf, ValueScale.LOG));

        final List<Object> labels = new ArrayList<>();
        for (Object layer : (List<Object>) spec.get("layers")) {
            final Object label = ((Map<String, Object>) layer).get("label");
            if (label != null) {
                labels.add(label);
            }
        }
        // 3 of 4 values are ≤ 99, the warning limit; all of them are ≤ 999, the error limit
        // In the rows chosen so that no line crosses a label (MTR-7)
        assertEquals(Set.of("Warning: 75% ≤ 99", "Error: 100% ≤ 999"), labels.stream().map(Object::toString)
                .map(label -> label.replace(" →", "")).collect(Collectors.toSet()));
        assertEquals(2, labels.size());
    }
}
