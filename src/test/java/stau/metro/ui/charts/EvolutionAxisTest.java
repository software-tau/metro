package stau.metro.ui.charts;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Source;

import java.util.List;
import java.util.Map;

import static stau.metro.testutil.Languages.english;

public class EvolutionAxisTest extends BasePlatformTestCase {

    private static final Limit WARNING = limit(ThresholdLevel.WARNING, 31);
    private static final Limit ERROR = limit(ThresholdLevel.ERROR, 47);

    private static Limit limit(ThresholdLevel level, double value) {
        return new Limit(Side.ABOVE, level, value, Source.REFERENCE);
    }

    private static EvolutionAxis axis(double min, double max, Limit... limits) {
        return EvolutionAxis.of(min, max, false, List.of(limits));
    }

    private static void assertRange(double lower, double upper, EvolutionAxis axis) {
        assertEquals(lower, axis.lower(), 1e-9);
        assertEquals(upper, axis.upper(), 1e-9);
    }

    public void testItCoversAQuarterOfTheValuesAtLeast() {
        assertRange(108.75, 141.25, axis(120, 130));
        assertRange(10, 130, axis(10, 130));
        assertRange(87.5, 112.5, axis(100, 100));
    }

    public void testItDoesNotGoBelowZeroNorAboveOneHundredPercent() {
        assertRange(0, 2, axis(0, 0));
        assertRange(0, 1, axis(0, 1));
        assertRange(0.75, 1, EvolutionAxis.of(0.98, 1, true, List.of()));
        assertRange(0, 0.1, EvolutionAxis.of(0, 0, true, List.of()));
    }

    public void testItGoesOnToTheThresholdsThatAreNear() {
        final EvolutionAxis axis = axis(50, 60, WARNING, ERROR);
        assertEquals(List.of(ERROR), axis.lines());
        assertEquals(List.of(WARNING), axis.below());
        assertRange(47, 62.5, axis);
        // a value on its way to them
        final EvolutionAxis under = axis(20, 28, WARNING, ERROR);
        assertEquals(List.of(WARNING), under.lines());
        assertEquals(List.of(ERROR), under.above());
        assertRange(20, 31, under);
    }

    public void testTheNearestOfTheFarThresholdsIsFirst() {
        assertEquals(List.of(ERROR, WARNING), axis(120, 130, WARNING, ERROR).below());
        assertEquals(List.of(WARNING, ERROR), axis(2, 3, ERROR, WARNING).above());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> label(EvolutionAxis axis, List<Object> values, String text) {
        final List<Object> x = new java.util.ArrayList<>();
        for (int i = 0; i < values.size(); i++) {
            x.add(i + 1.0);
        }
        return axis.limitLayers(x, values, 0.5, values.size() + 0.5, limit -> text).stream()
                .map(layer -> (Map<String, Object>) layer).filter(layer -> layer.get("label") != null)
                .findFirst().orElseThrow();
    }

    // The label of a line goes where the values do not pass
    public void testTheLabelOfALineIsBesideTheValues() {
        final EvolutionAxis axis = axis(44, 54, ERROR);
        final Map<String, Object> free = label(axis, List.of(44.0, 44.0, 44.0, 54.0), "Error > 47");
        assertEquals(List.of("left", "bottom"), List.of(free.get("hjust"), free.get("vjust")));
        final Map<String, Object> under = label(axis, List.of(47.5, 47.5, 44.0, 54.0), "Error > 47");
        assertEquals(List.of("left", "top"), List.of(under.get("hjust"), under.get("vjust")));
        final Map<String, Object> end = label(axis, List.of(44.0, 54.0, 44.0, 44.0), "Error > 47 (reference)");
        assertEquals(List.of("right", "bottom"), List.of(end.get("hjust"), end.get("vjust")));
        // the values pass by both ends
        final Map<String, Object> between = label(axis, List.of(47.0, 54.0, 54.0, 54.0, 54.0, 47.0), "Error > 47");
        assertEquals("left", between.get("hjust"));
        assertTrue(between.toString(), (Double) between.get("x") > 1.5 && (Double) between.get("x") < 5);
    }

    public void testTheLabelsOfTheFarThresholdsAreOutOfTheReachOfTheValues() {
        english(() -> {
            final EvolutionAxis axis = axis(120, 130, WARNING, ERROR);
            final Map<String, Object> first = label(axis, List.of(120.0, 130.0), "Error > 47");
            assertEquals("↓ Error > 47", first.get("label"));
            final List<?> drawn = (List<?>) axis.scale("WMC", true, false).get("limits");
            final double row = (axis.upper() - axis.lower()) * 0.06;
            assertEquals(axis.lower() - 2 * row, (Double) drawn.get(0), 1e-9);
            assertEquals(axis.upper(), (Double) drawn.get(1), 1e-9);
            assertEquals(axis.lower() - row, (Double) first.get("y"), 1e-9);
        });
    }
}
