package stau.metro.ui.charts;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Source;

import java.util.List;
import java.util.Map;

import static stau.metro.testutil.Languages.english;

/// MTR-7: the dashed line of a threshold never runs through the label of another one.
@SuppressWarnings("unchecked")
public class LimitLinesTest extends BasePlatformTestCase {

    private static final double TOP = 100;
    private static final double STEP = 10;

    private static List<Map<String, Object>> layers(List<Limit> limits, double xMin, double xMax) {
        return english(() -> SpecSupport.limitLines(limits, Limit::value, limit -> limit.level() + " " + limit.value(),
                xMin, xMax, TOP, STEP, Double.NaN)).stream().map(layer -> (Map<String, Object>) layer).toList();
    }

    private static List<Map<String, Object>> geoms(List<Map<String, Object>> layers, String geom) {
        return layers.stream().filter(layer -> geom.equals(layer.get("geom"))).toList();
    }

    /// A line crosses a label when it reaches the row of the label and is on the side the label runs towards, closer
    /// than the label is long; a character is taken as 2.5% of the range, wider than the estimate of the chart
    private static void assertNoLineCrossesALabel(List<Map<String, Object>> layers, double range) {
        for (Map<String, Object> text : geoms(layers, "text")) {
            final double x = (Double) text.get("x");
            final double bottom = (Double) text.get("y") - STEP;
            final boolean towardsRight = "left".equals(text.get("hjust"));
            final double length = text.get("label").toString().length() * 0.025 * range;
            for (Map<String, Object> line : geoms(layers, "segment")) {
                final double lineX = (Double) line.get("x");
                final double ahead = towardsRight ? lineX - x : x - lineX;
                assertFalse(text.get("label") + " is crossed by the line at " + lineX,
                        ahead > 0 && ahead <= length && (Double) line.get("yend") > bottom);
            }
        }
    }

    private static Limit above(ThresholdLevel level, double value) {
        return new Limit(Side.ABOVE, level, value, Source.REFERENCE);
    }

    private static Limit below(ThresholdLevel level, double value) {
        return new Limit(Side.BELOW, level, value, Source.PROFILE);
    }

    // The example of the card: Weighted Method Complexity of Commons Collections, warning 31 and error 47
    public void testTheErrorLineDoesNotCrossTheWarningLabelWhenTheyAreClose() {
        final List<Map<String, Object>> layers = layers(List.of(above(ThresholdLevel.WARNING, 31),
                above(ThresholdLevel.ERROR, 47)), -10, 190);

        assertNoLineCrossesALabel(layers, 200);
        final List<Map<String, Object>> texts = geoms(layers, "text");
        assertEquals("WARNING 31.0", texts.get(0).get("label"));
        assertEquals(TOP, texts.get(0).get("y"));
        assertEquals("left", texts.get(0).get("hjust"));
        assertEquals("left", texts.get(1).get("hjust"));
    }

    public void testEachLineGoesFromTheAxisUpToItsLabel() {
        final List<Map<String, Object>> layers = layers(List.of(above(ThresholdLevel.WARNING, 31),
                above(ThresholdLevel.ERROR, 47)), -10, 190);

        final List<Map<String, Object>> lines = geoms(layers, "segment");
        final List<Map<String, Object>> texts = geoms(layers, "text");
        assertEquals(2, lines.size());
        for (int i = 0; i < lines.size(); i++) {
            assertEquals(0.0, lines.get(i).get("y"));
            assertEquals(lines.get(i).get("x"), lines.get(i).get("xend"));
            assertEquals(texts.get(i).get("y"), lines.get(i).get("yend"));
            assertEquals("dashed", lines.get(i).get("linetype"));
        }
    }

    // Lower is worse: the error limit is on the left of the warning one, so its label goes on top
    public void testBelowLimitsPutTheLeftLabelOnTop() {
        final List<Map<String, Object>> layers = layers(List.of(below(ThresholdLevel.WARNING, 0.3),
                below(ThresholdLevel.ERROR, 0.2)), 0, 1);

        assertNoLineCrossesALabel(layers, 1);
        assertEquals("ERROR 0.2", geoms(layers, "text").get(0).get("label"));
    }

    // A label on the right side runs to the left; the one before it then runs to the left too, over no line
    public void testLabelsOnBothSidesOfTheMiddleDoNotCrossEachOther() {
        assertNoLineCrossesALabel(layers(List.of(above(ThresholdLevel.WARNING, 60),
                above(ThresholdLevel.ERROR, 80)), 0, 100), 100);
    }

    public void testFourLimitsCrossNoLabel() {
        assertNoLineCrossesALabel(layers(List.of(above(ThresholdLevel.WARNING, 10), above(ThresholdLevel.ERROR, 20),
                below(ThresholdLevel.WARNING, 5), below(ThresholdLevel.ERROR, 2)), 0, 25), 25);
    }

    public void testALimitBeyondTheDataHasNoLineAndIsNotCrossed() {
        final List<Map<String, Object>> layers = layers(List.of(above(ThresholdLevel.WARNING, 20),
                above(ThresholdLevel.ERROR, 1000)), 0, 25);

        assertEquals(1, geoms(layers, "segment").size());
        assertNoLineCrossesALabel(layers, 25);
    }

    // The cumulative chart has its labels low: each line goes on from the top row of labels to the top of the plot
    public void testWithALineTopEachLineGoesOnAboveTheLabels() {
        final List<Map<String, Object>> layers = english(() -> SpecSupport.limitLines(
                List.of(above(ThresholdLevel.WARNING, 31), above(ThresholdLevel.ERROR, 47)), Limit::value,
                limit -> limit.level() + " " + limit.value(), -10, 190, 20, 8, 100)).stream()
                .map(layer -> (Map<String, Object>) layer).toList();

        final List<Map<String, Object>> upper = geoms(layers, "segment").stream()
                .filter(line -> (Double) line.get("y") > 0).toList();
        assertEquals(2, upper.size());
        for (Map<String, Object> line : upper) {
            assertEquals(100.0, line.get("yend"));
        }
        // that of the top label goes on from its own row, and the other a little over the text it would touch
        assertEquals(List.of(20.0, 23.2), upper.stream().map(line -> (Double) line.get("y")).sorted().toList());
    }

    public void testOneLimitKeepsTheTopRowAndRunsToTheRight() {
        final Map<String, Object> text = geoms(layers(List.of(above(ThresholdLevel.WARNING, 7)), 0, 10), "text")
                .get(0);

        assertEquals(TOP, text.get("y"));
        assertEquals("left", text.get("hjust"));
    }
}
