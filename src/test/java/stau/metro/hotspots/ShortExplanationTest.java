package stau.metro.hotspots;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// The texts are measured by their characters
public class ShortExplanationTest extends BasePlatformTestCase {

    private static final Metric CC = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private static final Metric NESTING = MethodMetrics.NESTING_DEPTH;
    private static final Metric LINES = MethodMetrics.LINES_OF_CODE;

    private static Crossing crossing(Metric metric, double value, Severity severity, double limit) {
        final Limit crossed = new Limit(Side.ABOVE, severity == Severity.ERROR ? ThresholdLevel.ERROR
                : ThresholdLevel.WARNING, limit, Source.REFERENCE);
        return new Crossing(metric, value, crossed, severity, Crossing.excess(value, crossed));
    }

    private static HotSpot hotSpot(MetricLevel level, String element, Crossing... crossings) {
        return new HotSpot(level, element, List.of(crossings), Change.NONE);
    }

    private static final Crossing CC_ERROR = crossing(CC, 40, Severity.ERROR, 20);
    private static final Crossing NESTING_ERROR = crossing(NESTING, 9, Severity.ERROR, 5);
    private static final Crossing LINES_WARNING = crossing(LINES, 300, Severity.WARNING, 200);

    private static HotSpotGroup group(@Nullable HotSpot own, HotSpot... methods) {
        return new HotSpotGroup(MetricLevel.CLASS, "p.A", own, List.of(methods));
    }

    private static List<String> asItNarrows(ShortExplanation explanation) {
        final List<String> texts = new ArrayList<>();
        for (int room = 200; room >= 0; room--) {
            final String text = explanation.fit(room, String::length).text();
            if (texts.isEmpty() || !texts.getLast().equals(text)) {
                texts.add(text);
            }
        }
        return texts;
    }

    // The icon says "error": the value that is only beyond the threshold of the warning is the one that has a word
    public void testOnlyTheValuesOfAnotherSeverityThanTheIconSayTheirs() {
        final HotSpot method = hotSpot(MetricLevel.METHOD, "p.A.m()", CC_ERROR, NESTING_ERROR, LINES_WARNING);
        final HotSpot warning = hotSpot(MetricLevel.METHOD, "p.A.n()", LINES_WARNING);
        assertEquals("Cyclomatic 40 > 20 · NBD 9 > 5 · LOC 300 > warning 200",
                english(() -> ShortExplanation.of(method).whole()));
        assertEquals("Ciclomática 40 > 20 · NBD 9 > 5 · LOC 300 > aviso 200",
                spanish(() -> ShortExplanation.of(method).whole()));
        assertEquals("Lines of Code 300 > 200", english(() -> ShortExplanation.of(warning).whole()));
    }

    // Whole parts go from the end, then the name of the metric, and the value and its limit stay to the last
    public void testANarrowCellCutsNoNumber() {
        final HotSpot method = hotSpot(MetricLevel.METHOD, "p.A.m()", CC_ERROR, NESTING_ERROR, LINES_WARNING);
        assertEquals(List.of("Cyclomatic 40 > 20 · NBD 9 > 5 · LOC 300 > warning 200",
                        "Cyclomatic 40 > 20 · NBD 9 > 5 …", "Cyclomatic 40 > 20 …", "v(G) 40 > 20 …", "v(G) 40 > 20"),
                english(() -> asItNarrows(ShortExplanation.of(method))));
        final HotSpot single = hotSpot(MetricLevel.METHOD, "p.A.m()", CC_ERROR);
        assertEquals(List.of("Cyclomatic 40 > 20", "v(G) 40 > 20"),
                english(() -> asItNarrows(ShortExplanation.of(single))));
    }

    public void testTheReasonOfAnAcceptanceGoesBeforeTheValue() {
        final HotSpot accepted = new HotSpot(MetricLevel.METHOD, "p.A.m()", List.of(CC_ERROR), Change.NONE,
                Map.of(CC, new Acceptance(CC, "p.A.m()", 40, "Generated parser")));
        assertEquals(List.of("Cyclomatic 40 > 20 (accepted: Generated parser)",
                        "v(G) 40 > 20 (accepted: Generated parser)", "Cyclomatic 40 > 20 …", "v(G) 40 > 20 …",
                        "v(G) 40 > 20"),
                english(() -> asItNarrows(ShortExplanation.of(accepted))));
    }

    // So that the narrow column has room for the three dots of any row, or some would say that there is more and some not
    public void testTheShortestTextSaysThatThereIsMore() {
        assertEquals("v(G) 40 > 20 …", english(() -> ShortExplanation.of(hotSpot(MetricLevel.METHOD, "p.A.m()", CC_ERROR,
                NESTING_ERROR)).shortestCut()));
        assertEquals("v(G) 40 > 20",
                english(() -> ShortExplanation.of(hotSpot(MetricLevel.METHOD, "p.A.m()", CC_ERROR)).shortestCut()));
    }

    // The error of the row is that of a method: a warning of the class would not say why the icon is red
    public void testTheRowOfAClassStartsWithTheMethodThatGivesItsSeverity() {
        final HotSpot method = hotSpot(MetricLevel.METHOD, "p.A.m()", CC_ERROR, LINES_WARNING);
        final HotSpot own = hotSpot(MetricLevel.CLASS, "p.A", crossing(LINES, 900, Severity.WARNING, 200));
        final ShortExplanation explanation = english(() -> ShortExplanation.of(group(own, method), method));

        assertEquals(List.of("in a method: Cyclomatic 40 > 20 · LOC 900 > warning 200 · methods beyond thresholds: 1",
                        "in a method: Cyclomatic 40 > 20 · LOC 900 > warning 200 …",
                        "in a method: Cyclomatic 40 > 20 …", "in a method: v(G) 40 > 20 …", "v(G) 40 > 20 …",
                        "v(G) 40 > 20"),
                english(() -> asItNarrows(explanation)));
        assertFalse(explanation.fit(200, String::length).ofMethod());
        assertTrue("its color says that it is of a method", explanation.fit(15, String::length).ofMethod());
        assertEquals("en un método: Ciclomática 40 > 20 · LOC 900 > aviso 200 · métodos fuera de umbral: 1",
                spanish(() -> ShortExplanation.of(group(own, method), method).whole()));

        assertEquals("a class that is there only for its methods",
                "in a method: Cyclomatic 40 > 20 · methods beyond thresholds: 1 · errors: 1",
                english(() -> ShortExplanation.of(group(null, method), method).whole()));
    }

    // Sorted by Priority, a row can show the number of a method that is only a warning
    public void testAMethodThatIsNotAsBadAsItsClassDoesNotGoFirst() {
        final HotSpot method = hotSpot(MetricLevel.METHOD, "p.A.m()", LINES_WARNING);
        final HotSpot own = hotSpot(MetricLevel.CLASS, "p.A", CC_ERROR);
        assertEquals("Cyclomatic 40 > 20 · methods beyond thresholds: 1",
                english(() -> ShortExplanation.of(group(own, method), method).whole()));
    }

    public void testThePackageStartsWithWhatItHasInside() {
        final HotSpot method = hotSpot(MetricLevel.METHOD, "p.A.m()", CC_ERROR);
        final HotSpotSection section = new HotSpotSection(MetricLevel.PACKAGE, "p",
                hotSpot(MetricLevel.PACKAGE, "p", LINES_WARNING), List.of(group(null, method)), 0, List.of());
        assertEquals(List.of("inside: 1 · errors: 1 · Lines of Code 300 > warning 200",
                        "inside: 1 · errors: 1 · LOC 300 > warning 200", "inside: 1 · errors: 1 …", "inside: 1 …",
                        "inside: 1"),
                english(() -> asItNarrows(ShortExplanation.of(section, method))));
    }
}
