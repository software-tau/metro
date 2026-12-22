package stau.metro.ui.charts;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.catalog.Direction;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartElement;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

public class MapTextsTest extends BasePlatformTestCase {

    private static final List<Limit> CC_LIMITS = List.of(
            new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10, Source.REFERENCE),
            new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE));

    private static ChartData data(List<Limit> limits, List<ChartElement> elements) {
        return new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE, limits, false, elements);
    }

    private static ChartElement el(String name, Double value, Severity zone) {
        return new ChartElement(name, value, null, zone, Severity.NONE);
    }

    private static final ChartElement BIG = el("p.A.big(List<String>)", 23.0, Severity.ERROR);
    private static final MapItem BIG_ITEM = new MapItem(BIG, "A.big(List<String>)", 45, MapFill.ERROR);

    public void testTheTooltipOfAValueBeyondALimit() {
        final ChartData data = data(CC_LIMITS, List.of(BIG));
        assertEquals(List.of("p.A.big(List<String>)", "v(G): 23", "23 > error 20 · reference value", "Lines: 45"),
                english(() -> MapTexts.tooltipLines(data, BIG_ITEM)));
        assertEquals("Líneas: 45", spanish(() -> MapTexts.tooltipLines(data, BIG_ITEM)).get(3));
    }

    public void testTheTooltipWithoutThresholdsAndWithoutValue() {
        final ChartElement valued = el("p.A.m()", 7.0, Severity.NONE);
        final ChartElement empty = el("p.A.m()", null, Severity.NONE);
        final ChartData data = data(List.of(), List.of(valued));
        assertEquals(List.of("p.A.m()", "v(G): 7", "Lines: 3"), english(() -> MapTexts.tooltipLines(data,
                new MapItem(valued, "A.m()", 3, MapFill.Q1))));
        assertEquals(List.of("p.A.m()", "v(G): no value", "Lines: 3"), english(() -> MapTexts.tooltipLines(data,
                new MapItem(empty, "A.m()", 3, MapFill.NO_VALUE))));
    }

    public void testTheTooltipEscapesItsLines() {
        final ChartData data = data(CC_LIMITS, List.of(BIG));
        assertEquals("<html>p.A.big(List&lt;String&gt;)<br>v(G): 23<br>23 &gt; error 20 · reference value"
                + "<br>Lines: 45</html>", english(() -> MapTexts.tooltip(data, BIG_ITEM)));
    }

    private static List<String> legend(boolean thresholds, Set<MapFill> used) {
        return english(() -> MapTexts.legend(thresholds, used)).stream()
                .map(entry -> entry.fill() + "=" + entry.text()).toList();
    }

    public void testTheLegend() {
        assertEquals(List.of("INSIDE=OK", "WARNING=Warning", "ERROR=Error"),
                legend(true, Set.of(MapFill.INSIDE, MapFill.ERROR)));
        assertEquals(List.of("INSIDE=OK", "WARNING=Warning", "ERROR=Error", "NO_VALUE=No value"),
                legend(true, Set.of(MapFill.INSIDE, MapFill.NO_VALUE)));
        assertEquals(List.of("Q1=Lower values", "Q2=", "Q3=", "Q4=", "Q5=Higher values"),
                legend(false, Set.of(MapFill.Q1, MapFill.Q5)));
    }

    private static MapGroup root(List<ChartElement> elements) {
        final Map<String, CodeSpan> spans = new HashMap<>();
        spans.put("p.A.big()", new CodeSpan("p", "/src/p/A.java", 0, 100, 12));
        spans.put("p.A.ok()", new CodeSpan("p", "/src/p/A.java", 200, 300, 6));
        spans.put("q.B.none()", new CodeSpan("q", "/src/q/B.java", 0, 100, 6));
        return MapGroup.of(MetricLevel.METHOD, true, elements, spans);
    }

    private static final List<ChartElement> THREE = List.of(el("p.A.big()", 23.0, Severity.ERROR),
            el("p.A.ok()", 4.0, Severity.OK), el("q.B.none()", null, Severity.NONE));

    public void testTheSummary() {
        final ChartData data = data(CC_LIMITS, THREE);
        final MapGroup root = root(THREE);
        assertEquals(List.of("Methods: 3 · lines: 24", "Without code, not in the map: 1",
                        "The size of a rectangle is its lines of code. Double-click a package or file to zoom into it, and an element to select it in the results table.",
                        "Keyboard: arrows move, Enter opens the code of an element or zooms into a package or file, Shift+Enter selects the element in the results table, Esc goes up one level."),
                english(() -> MapTexts.summary(data, root, 1)));
        final List<String> none = english(() -> MapTexts.summary(data, root, 0));
        assertEquals(3, none.size());
        assertEquals("Methods: 3 · lines: 24", none.get(0));
        assertEquals("Métodos: 3 · líneas: 24", spanish(() -> MapTexts.summary(data, root, 0)).get(0));
    }

    public void testTheAccessibleTexts() {
        final ChartData data = data(CC_LIMITS, THREE);
        final MapGroup root = root(THREE);
        assertEquals("Map of Cyclomatic Complexity", english(() -> MapTexts.accessibleName(data)));
        assertEquals("3 elements: 1 beyond the error limit, 0 beyond the warning limit",
                english(() -> MapTexts.accessibleDescription(data, root)));
        final ChartData plain = data(List.of(), THREE);
        assertEquals("3 elements, coloured from the lowest to the highest value",
                english(() -> MapTexts.accessibleDescription(plain, root)));
    }

    public void testTheAccessibleTextsOfOneElementAreInTheSingular() {
        final List<ChartElement> one = List.of(el("p.A.big()", 23.0, Severity.ERROR));
        final MapGroup root = root(one);
        assertEquals("1 element: 1 beyond the error limit, 0 beyond the warning limit",
                english(() -> MapTexts.accessibleDescription(data(CC_LIMITS, one), root)));
        assertEquals("1 elemento: 1 por encima del límite de error, 0 del de aviso",
                spanish(() -> MapTexts.accessibleDescription(data(CC_LIMITS, one), root)));
        assertEquals("1 element, coloured from the lowest to the highest value",
                english(() -> MapTexts.accessibleDescription(data(List.of(), one), root)));
        assertEquals("p: 1 element, 12 lines. Press Enter to zoom in.",
                english(() -> MapTexts.focusDescription(data(CC_LIMITS, one), root.groups().get(0))));
    }

    public void testWhatAScreenReaderSaysOfTheNodeTheKeyboardIsOn() {
        final ChartData data = data(CC_LIMITS, THREE);
        final MapGroup root = root(THREE);
        final MapGroup p = root.groups().get(0);
        assertEquals("p.A.big(List<String>). v(G): 23. 23 > error 20 · reference value. Lines: 45",
                english(() -> MapTexts.focusDescription(data, BIG_ITEM)));
        assertEquals("p: 2 elements, 18 lines. Press Enter to zoom in.",
                english(() -> MapTexts.focusDescription(data, p)));
        assertEquals("p: 2 elementos, 18 líneas. Pulsa Intro para entrar.",
                spanish(() -> MapTexts.focusDescription(data, p)));
    }

    public void testTheBreadcrumbSaysWhereTheMapIsZoomedIn() {
        final MapGroup file = new MapGroup("A.java", List.of(), List.of(), 0);
        final MapGroup pack = new MapGroup("p", List.of(file), List.of(), 0);
        final MapGroup defaultPack = new MapGroup("", List.of(file), List.of(), 0);
        final MapGroup root = new MapGroup("", List.of(pack, defaultPack), List.of(), 0);
        assertEquals("Whole map", english(() -> MapTexts.breadcrumb(List.of(root))));
        assertEquals("Whole map › p › A.java", english(() -> MapTexts.breadcrumb(List.of(root, pack, file))));
        assertEquals("Whole map › (default package)", english(() -> MapTexts.breadcrumb(List.of(root, defaultPack))));
        assertEquals("Todo el mapa › p", spanish(() -> MapTexts.breadcrumb(List.of(root, pack))));
    }

    public void testTheKeyboardHintIsInBothLanguages() {
        final ChartData data = data(CC_LIMITS, THREE);
        final MapGroup root = root(THREE);
        final List<String> english = english(() -> MapTexts.summary(data, root, 0));
        assertTrue(english.get(2), english.get(2).startsWith("Keyboard: arrows move, Enter"));
        final List<String> spanish = spanish(() -> MapTexts.summary(data, root, 0));
        assertTrue(spanish.get(2), spanish.get(2).startsWith("Teclado: las flechas se mueven, Intro"));
    }

    public void testTheTitleOfTheDefaultPackage() {
        assertEquals("(default package)", english(() -> MapTexts.groupTitle(
                new MapGroup("", List.of(), List.of(), 0))));
        assertEquals("p.q", english(() -> MapTexts.groupTitle(new MapGroup("p.q", List.of(), List.of(), 0))));
    }
}
