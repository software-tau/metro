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
import java.util.List;
import java.util.Map;

import static stau.metro.testutil.Languages.english;
import static stau.metro.thresholds.Severity.*;
import static stau.metro.ui.charts.SpecLookup.scale;

@SuppressWarnings("unchecked")
public class HistogramSpecTest extends BasePlatformTestCase {

    private static final List<Limit> CC_LIMITS = List.of(
            new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10, Source.REFERENCE),
            new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE));

    private static ChartElement now(double value, Severity zone) {
        return new ChartElement("e" + value, value, null, zone, NONE);
    }

    private static ChartData complexity(ChartElement... elements) {
        return new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE, CC_LIMITS, false,
                List.of(elements));
    }

    private static Map<String, Object> build(ChartData data) {
        return HistogramSpec.build(data, Binning.of(data.elements(), data.limits(), data.isRatio()));
    }

    private static List<Map<String, Object>> layers(Map<String, Object> spec, String geom) {
        final List<Map<String, Object>> found = new ArrayList<>();
        for (Object layer : (List<Object>) spec.get("layers")) {
            if (geom.equals(((Map<String, Object>) layer).get("geom"))) {
                found.add((Map<String, Object>) layer);
            }
        }
        return found;
    }

    // D-06: data with floating point noise below the tolerance is whole for the histogram labels, as for {1, 2, 3}
    public void testNoiseBelowTheToleranceLabelsTheBarsAsWholeNumbers() {
        final Object exact = english(() -> layers(build(complexity(now(1, NONE), now(2, NONE), now(3, NONE))),
                "rect").get(0).get("data"));
        final Object noisy = english(() -> layers(build(complexity(now(1, NONE), now(2, NONE),
                now(3.00000001, NONE))), "rect").get(0).get("data"));

        assertEquals(((Map<String, Object>) exact).get("tip"), ((Map<String, Object>) noisy).get("tip"));
    }

    private static List<Object> column(Map<String, Object> layer, String name) {
        return (List<Object>) ((Map<String, Object>) layer.get("data")).get(name);
    }

    public void testZonesAreStackedInsideABin() {
        final ChartData data = complexity(now(10, OK), now(12, WARNING));
        final Binning.Result bins = new Binning.Result(List.of(new Binning.Bin(9, 15, 2, 3, 0, 0)), false, true);

        final Map<String, Object> rects = layers(english(() -> HistogramSpec.build(data, bins)), "rect").get(0);

        assertEquals(List.of("OK", "WARNING"), column(rects, "zone"));
        assertEquals(List.of(0.0, 2.0), column(rects, "ymin"));
        assertEquals(List.of(2.0, 5.0), column(rects, "ymax"));
        assertEquals("10–12: 5 · Warning: 3", column(rects, "tip").get(1));
    }

    // One class beyond the error threshold among hundreds was less than a pixel, and the outline of the bars covered it
    public void testAZoneWithOneElementAmongHundredsIsSeen() {
        final ChartData data = complexity(now(5, OK), now(12, WARNING), now(25, ERROR));
        final Binning.Result bins = new Binning.Result(List.of(new Binning.Bin(0, 10, 492, 0, 0, 0),
                new Binning.Bin(10, 20, 100, 0, 1, 0), new Binning.Bin(20, 30, 0, 0, 1, 0)), false, true);
        for (final boolean compact : new boolean[]{false, true}) {
            final Map<String, Object> spec = english(() -> HistogramSpec.build(data, bins, compact));
            final Map<String, Object> rects = layers(spec, "rect").get(0);
            final double height = ((List<Double>) scale(spec, "y").get("limits")).get(1);
            final List<Object> from = column(rects, "ymin");
            final List<Object> to = column(rects, "ymax");

            assertEquals(List.of("OK", "OK", "ERROR", "ERROR"), column(rects, "zone"));
            for (int i = 2; i < 4; i++) {
                final double share = ((Double) to.get(i) - (Double) from.get(i)) / height;
                assertTrue(compact + " " + share, share >= (compact ? 0.0249 : 0.0099));
            }
            // it is taken from the largest part of its bar, which ends at its count
            assertEquals(492.0, to.get(0));
            assertEquals(from.get(2), to.get(1));
            assertEquals(101.0, (Double) to.get(2), 1e-9);
            // what is said is the count
            assertEquals("21–25: 1 · Error: 1", column(rects, "tip").get(3));
            assertEquals("11–20: 101 · Error: 1", column(rects, "tip").get(2));
            assertEquals("no outline", 0.0, rects.get("size"));
        }
    }

    // Two zones that need their least height did not make a bar of 10 higher than the one of 15 beside it
    public void testABarWithMoreElementsIsNeverLower() {
        final ChartData data = complexity(now(5, OK), now(12, WARNING), now(25, ERROR));
        final Binning.Result bins = new Binning.Result(List.of(new Binning.Bin(0, 10, 312, 0, 0, 0),
                new Binning.Bin(10, 20, 0, 15, 0, 0), new Binning.Bin(20, 30, 0, 5, 5, 0)), false, true);

        final Map<String, Object> rects = layers(english(() -> HistogramSpec.build(data, bins, true)), "rect").get(0);

        final List<Object> tops = column(rects, "ymax");
        assertEquals(List.of("OK", "WARNING", "WARNING", "ERROR"), column(rects, "zone"));
        assertEquals(15.0, tops.get(1));
        assertTrue(tops.toString(), (Double) tops.get(3) < 15);
        assertTrue(tops.toString(), (Double) tops.get(3) - (Double) tops.get(2) > 3);
    }

    public void testTheCountIsOverWhatIsDrawnOfTheBar() {
        final ChartData data = complexity(now(5, OK), now(25, ERROR));
        final Binning.Result bins = new Binning.Result(List.of(new Binning.Bin(0, 10, 492, 0, 0, 0),
                new Binning.Bin(20, 30, 0, 0, 1, 0)), false, true);

        final Map<String, Object> spec = english(() -> HistogramSpec.build(data, bins));

        final Map<String, Object> counts = layers(spec, "text").stream().filter(layer -> layer.get("data") != null)
                .findFirst().orElseThrow();
        assertEquals(List.of("492", "1"), column(counts, "label"));
        assertEquals(column(layers(spec, "rect").get(0), "ymax"), column(counts, "y"));
    }

    // MTR-92: the small histogram of the threshold editor has the bars and the lines of the limits, no counts and no legend
    public void testTheCompactHistogramHasNoCountsAndNoLegendButKeepsTheLimitLines() {
        final ChartData data = complexity(now(5, OK), now(12, WARNING), now(25, Severity.ERROR));
        final Binning.Result bins = Binning.of(data.elements(), data.limits(), data.isRatio());

        final Map<String, Object> full = english(() -> HistogramSpec.build(data, bins));
        final Map<String, Object> compact = english(() -> HistogramSpec.build(data, bins, true));

        assertEquals(1, layers(full, "text").stream().filter(layer -> layer.get("data") != null).count());
        assertEquals(0, layers(compact, "text").stream().filter(layer -> layer.get("data") != null).count());
        assertEquals(layers(full, "segment").stream().map(layer -> layer.get("x")).toList(),
                layers(compact, "segment").stream().map(layer -> layer.get("x")).toList());
        assertEquals(2, layers(compact, "segment").size());
        assertEquals("none", SpecLookup.scale(compact, "fill").get("guide"));
        assertNull(SpecLookup.scale(full, "fill").get("guide"));
        assertNull(PlotRenderer.validate(compact));
    }

    private static List<Object> tips(ChartData data) {
        final Map<String, Object> rects = layers(english(() -> build(data)), "rect").get(0);
        return column(rects, "tip");
    }

    private static ChartData ofValues(double... values) {
        final List<ChartElement> elements = new ArrayList<>();
        for (double value : values) {
            elements.add(now(value, NONE));
        }
        return new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE, List.of(), false,
                elements);
    }

    // G-06: no "-0" from floating point noise in the edges of the bars
    public void testTheRangesOfDecimalDataHaveNoNegativeZero() {
        final List<Object> tips = tips(ofValues(0, 0.2, 0.5, 1));

        for (Object tip : tips) {
            assertFalse(tip.toString(), tip.toString().matches(".*(^|[^0-9.])-0([^.0-9]|$).*"));
        }
        assertEquals("0–0.05: 1", tips.get(0));
    }

    public void testTheEdgesOfTheBarsAreRoundedToTheirDecimals() {
        final Binning.Result result = Binning.of(List.of(now(0, NONE), now(0.2, NONE), now(0.5, NONE), now(1, NONE)),
                List.of(), false);

        for (Binning.Bin bin : result.bins()) {
            assertEquals(Math.rint(bin.lower() * 1e9) / 1e9, bin.lower(), 0.0);
            assertEquals(Math.rint(bin.upper() * 1e9) / 1e9, bin.upper(), 0.0);
            assertTrue(Math.copySign(1, bin.lower()) > 0 || bin.lower() != 0);
        }
    }

    // G-07: the first and the last range show the real minimum and maximum; whole numbers do not share an edge
    public void testTheRangesOfCountsStartAtTheMinimumAndDoNotShareAnEdge() {
        final List<Object> tips = tips(ofValues(0, 3, 120, 500));

        assertEquals(List.of("0–50: 2", "101–150: 1", "451–500: 1"), tips);
        assertFalse(tips.toString(), tips.toString().contains("-"));
    }

    public void testConsecutiveRangesOfWholeNumbersStartAfterThePreviousEdge() {
        final List<Object> tips = tips(ofValues(1, 4, 6, 9, 11, 15, 26, 30, 40, 60, 80, 100));

        final String text = tips.toString();
        assertTrue(text, text.contains("6–10"));
        assertTrue(text, text.contains("11–15"));
        assertFalse(text, text.contains("10–15"));
    }

    public void testTheRangesOfARatioStayBetweenZeroAndOneHundredPercent() {
        final ChartData data = new ChartData(ClassMetrics.PERCENT_METHODS_JAVADOCED, Direction.HIGHER_IS_BETTER,
                List.of(), false, List.of(now(0, NONE), now(0, NONE), now(1, NONE)));

        final List<Object> tips = tips(data);

        assertEquals("0%–5%: 2", tips.get(0));
        assertEquals("95%–100%: 1", tips.get(tips.size() - 1));
    }

    // U-07: a ratio can exceed 100 %, and then the last range reaches the real maximum
    public void testTheLastRangeOfARatioAboveOneHundredPercentReachesTheMaximum() {
        final ChartData data = new ChartData(ClassMetrics.PERCENT_METHODS_JAVADOCED, Direction.HIGHER_IS_BETTER,
                List.of(), false, List.of(now(0.2, NONE), now(0.5, NONE), now(1, NONE), now(3, NONE)));

        final List<Object> tips = tips(data);

        final String last = tips.get(tips.size() - 1).toString();
        assertTrue(last, last.contains("–"));
        assertTrue(last, last.contains("300%"));
    }

    /// MTR-106: the small histogram is about 120 px of plot and a label about 18 px: at the step of the big chart, 8%
    /// of the tallest bar, each label was drawn over the next
    public void testTheLabelsOfTheCompactHistogramAreARowOfTextApart() {
        final List<Limit> four = List.of(
                new Limit(Side.BELOW, ThresholdLevel.ERROR, 2, Source.PROFILE),
                new Limit(Side.BELOW, ThresholdLevel.WARNING, 4, Source.PROFILE),
                new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10, Source.REFERENCE),
                new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE));
        for (final List<Limit> limits : List.of(CC_LIMITS, four)) {
            final ChartData data = new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                    limits, false, List.of(now(5, OK), now(5, OK), now(5, OK), now(12, WARNING), now(25, ERROR)));
            final Map<String, Object> compact = english(() -> HistogramSpec.build(data,
                    Binning.of(data.elements(), data.limits(), data.isRatio()), true));

            final double height = ((List<Double>) scale(compact, "y").get("limits")).get(1);
            final List<Double> rows = layers(compact, "text").stream()
                    .map(layer -> ((Number) layer.get("y")).doubleValue()).sorted().toList();
            assertEquals(limits.size(), rows.size());
            for (int row = 1; row < rows.size(); row++) {
                final double apart = (rows.get(row) - rows.get(row - 1)) / height;
                assertTrue(limits.size() + " limits: " + apart, apart >= 0.149);
            }
            // every label is inside the plot, and the lowest ends above the tallest bar, three elements
            assertTrue(rows.get(rows.size() - 1) <= height);
            final double lowestEnd = rows.get(0) - 0.15 * height;
            assertTrue(limits.size() + " limits: " + lowestEnd, lowestEnd >= 3 - 1e-9);
            // a line ends at the row of its label; a limit beyond the data has a label and no line
            final List<Double> lineEnds = layers(compact, "segment").stream()
                    .map(layer -> ((Number) layer.get("yend")).doubleValue()).toList();
            assertFalse(lineEnds.isEmpty());
            assertTrue(rows + " " + lineEnds, rows.containsAll(lineEnds));
            assertNull(PlotRenderer.validate(compact));
        }
    }

    public void testTheBigHistogramKeepsItsRows() {
        final ChartData data = complexity(now(5, OK), now(5, OK), now(12, WARNING), now(25, ERROR));
        final Map<String, Object> full = english(() -> build(data));

        assertEquals(List.of(0.0, 2.4), scale(full, "y").get("limits"));
        final List<Double> rows = layers(full, "text").stream().filter(layer -> layer.get("data") == null)
                .map(layer -> ((Number) layer.get("y")).doubleValue()).sorted().toList();
        assertEquals(2, rows.size());
        assertEquals(2 * 1.18, rows.get(1), 1e-9);
        assertEquals(2 * 0.08, rows.get(1) - rows.get(0), 1e-9);
    }

    public void testOneLabelledLinePerLimit() {
        final Map<String, Object> spec = english(() -> build(complexity(now(4, OK), now(12, WARNING),
                now(23, ERROR))));

        final List<Map<String, Object>> lines = layers(spec, "segment");
        assertEquals(2, lines.size());
        assertEquals(10.5, lines.get(0).get("x"));
        assertEquals(20.5, lines.get(1).get("x"));
        final List<Object> labels = layers(spec, "text").stream().map(layer -> layer.get("label")).toList();
        assertTrue(labels.toString(), labels.contains("Warning > 10 (reference)"));
        assertTrue(labels.toString(), labels.contains("Error > 20 (reference)"));
    }

    public void testRatioLimitIsAFractionLabelledAsPercentage() {
        final Limit below = new Limit(Side.BELOW, ThresholdLevel.WARNING, 0.2, Source.PROFILE);
        final ChartData data = new ChartData(ClassMetrics.PERCENT_METHODS_JAVADOCED, Direction.HIGHER_IS_BETTER,
                List.of(below), false, List.of(now(0.1, WARNING), now(0.35, OK), now(0.9, OK)));

        final Map<String, Object> spec = english(() -> build(data));

        assertEquals(0.2, layers(spec, "segment").get(0).get("x"));
        final List<Object> labels = layers(spec, "text").stream().map(layer -> layer.get("label")).toList();
        assertTrue(labels.toString(), labels.contains("Warning < 20% (custom)"));
        assertTrue(((List<Object>) scale(spec, "x").get("labels")).stream().allMatch(l -> l.toString().endsWith("%")));
    }

    public void testLegendListsOnlyThePresentZones() {
        final Map<String, Object> fill = scale(english(() -> build(complexity(now(3, OK), now(12, WARNING)))), "fill");

        assertEquals(List.of("OK", "WARNING"), fill.get("breaks"));
        assertEquals(List.of("OK", "Warning"), fill.get("labels"));
        assertEquals(List.of("OK", "WARNING", "ERROR"), fill.get("limits"));
        assertEquals(3, ((List<Object>) fill.get("values")).size());
    }

    public void testWithoutThresholdsThereIsNoLegendNorLine() {
        final ChartData data = new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE, List.of(),
                false, List.of(now(1, NONE), now(3, NONE)));

        final Map<String, Object> spec = english(() -> build(data));

        assertTrue(layers(spec, "segment").isEmpty());
        assertEquals("none", scale(spec, "fill").get("guide"));
    }

    public void testSpanishAxesAndDecimalComma() {
        final Map<String, Object> spec = StauLocale.withOverride(StauLocale.SPANISH, () -> build(complexity(
                now(0.5, OK), now(1.25, OK), now(2.75, OK))));

        assertEquals("Complejidad ciclomática (v(G))", scale(spec, "x").get("name"));
        assertEquals("Métodos", scale(spec, "y").get("name"));
        assertTrue(scale(spec, "x").get("labels").toString(),
                ((List<Object>) scale(spec, "x").get("labels")).stream().anyMatch(l -> l.toString().contains(",")));
        assertEquals(List.of("Correcto"), scale(spec, "fill").get("labels"));
    }

    public void testSpanishLegendNamesTheZones() {
        final Map<String, Object> spec = StauLocale.withOverride(StauLocale.SPANISH, () -> build(complexity(
                now(4, OK), now(12, WARNING), now(23, ERROR))));

        assertEquals(List.of("Correcto", "Aviso", "Error"), scale(spec, "fill").get("labels"));
    }

    public void testBreaksAreDoublesAndTheSpecCanBeDrawn() {
        final Map<String, Object> spec = english(() -> build(complexity(now(4, OK), now(12, WARNING),
                now(23, ERROR), now(60, ERROR))));

        for (String aesthetic : List.of("x", "y")) {
            for (Object value : (List<Object>) scale(spec, aesthetic).get("breaks")) {
                assertTrue(aesthetic + " break " + value, value instanceof Double);
            }
        }
        assertNull(PlotRenderer.validate(spec));
    }

    public void testRatioOfZerosAndOnesHasPercentTicks() {
        final ChartData data = new ChartData(ClassMetrics.PERCENT_METHODS_JAVADOCED, Direction.HIGHER_IS_BETTER,
                List.of(new Limit(Side.BELOW, ThresholdLevel.WARNING, 0.8, Source.PROFILE)), false,
                List.of(now(0, WARNING), now(0, WARNING), now(1, OK)));

        final Map<String, Object> spec = english(() -> build(data));

        assertEquals(0.8, layers(spec, "segment").get(0).get("x"));
        assertEquals(List.of("0%", "20%", "40%", "60%", "80%", "100%"), scale(spec, "x").get("labels"));
    }

    // MTR-61: a limit far from the data does not stretch the axis; its label sits at the edge with an arrow
    public void testFarLimitDoesNotStretchTheAxisAndIsLabelledAtTheEdge() {
        final Limit error = new Limit(Side.ABOVE, ThresholdLevel.ERROR, 1000, Source.REFERENCE);
        final ChartData data = new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                List.of(error), false, List.of(now(1, OK), now(5, OK), now(12, OK), now(40, OK)));
        final Binning.Result bins = Binning.of(data.elements(), data.limits(), false);

        final Map<String, Object> spec = english(() -> HistogramSpec.build(data, bins));

        final List<Object> breaks = (List<Object>) scale(spec, "x").get("breaks");
        assertTrue(breaks.toString(), (Double) breaks.get(breaks.size() - 1) <= bins.max());
        assertTrue(layers(spec, "segment").isEmpty());
        final Map<String, Object> label = layers(spec, "text").get(1);
        assertEquals(bins.max(), label.get("x"));
        assertEquals("right", label.get("hjust"));
        assertTrue((String) label.get("label"), ((String) label.get("label")).endsWith("1,000 (reference) →"));
        assertNull(PlotRenderer.validate(spec));
    }

    public void testFarLimitBelowTheDataPointsLeft() {
        final Limit below = new Limit(Side.BELOW, ThresholdLevel.ERROR, -500, Source.REFERENCE);
        final ChartData data = new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                List.of(below), false, List.of(now(1, OK), now(5, OK), now(12, OK), now(40, OK)));
        final Binning.Result bins = Binning.of(data.elements(), data.limits(), false);

        final Map<String, Object> spec = english(() -> HistogramSpec.build(data, bins));

        assertTrue(layers(spec, "segment").isEmpty());
        final Map<String, Object> label = layers(spec, "text").get(1);
        assertEquals(bins.min(), label.get("x"));
        assertEquals("left", label.get("hjust"));
        assertTrue((String) label.get("label"), ((String) label.get("label")).startsWith("← "));
    }

    // The line of a limit was drawn over the count of the bar it crosses, the one that says where the errors begin: that
    // count goes after the lines, over the background
    public void testTheCountOfABarThatALimitCrossesIsDrawnOverItsLine() {
        final ChartData data = complexity(now(2, OK), now(12, WARNING), now(18, WARNING), now(25, ERROR));
        final Binning.Result bins = new Binning.Result(List.of(new Binning.Bin(0, 10, 1, 0, 0, 0),
                new Binning.Bin(10, 30, 0, 2, 1, 0)), false, true);

        final Map<String, Object> spec = english(() -> HistogramSpec.build(data, bins));

        final Map<String, Object> onBackground = layers(spec, "label").get(0);
        assertEquals("only the bar with a line in it", List.of("3"), column(onBackground, "label"));
        final List<Object> all = (List<Object>) spec.get("layers");
        assertTrue(all.indexOf(onBackground) > all.lastIndexOf(layers(spec, "segment").getLast()));
        assertNull(PlotRenderer.validate(spec));
    }

    public void testLimitsInsideTheRangeKeepTheirLines() {
        final Map<String, Object> spec = english(() -> build(complexity(now(1, OK), now(12, WARNING),
                now(25, ERROR))));

        assertEquals(2, layers(spec, "segment").size());
    }
}
