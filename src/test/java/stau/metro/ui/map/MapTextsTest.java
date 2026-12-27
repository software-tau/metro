package stau.metro.ui.map;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.List;
import java.util.Map;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

public class MapTextsTest extends BasePlatformTestCase {

    private static final MapItem BIG =
            new MapItem(SampleMap.method("p.A.big(List<String>)"), "A.big(List<String>)", 1234);
    private final MapColoring coloring = new MapColoring("Cyclomatic complexity", "Methods", true,
            Map.of(BIG.element(), MapFill.ERROR), SampleMap.legend(), element -> "23",
            element -> List.of("v(G): 23 > error 20"), null);

    public void testTheTooltipOfAnElement() {
        assertEquals(List.of("p.A.big(List<String>)", "v(G): 23 > error 20", "1,234 lines"),
                english(() -> MapTexts.tooltipLines(coloring, BIG)));
        assertEquals("1.234 líneas", spanish(() -> MapTexts.tooltipLines(coloring, BIG)).getLast());
        assertEquals("1 line", english(() -> MapTexts.tooltipLines(coloring,
                new MapItem(BIG.element(), "A.big()", 1))).getLast());
    }

    public void testTheTooltipEscapesItsLines() {
        assertEquals("<html>p.A.big(List&lt;String&gt;)<br>v(G): 23 &gt; error 20<br>1,234 lines</html>",
                english(() -> MapTexts.tooltip(coloring, BIG)));
    }

    public void testTheTooltipOfAPackageSaysHowToGoIn() {
        final MapGroup p = SampleMap.tree().groups().get(0);
        assertEquals("<html>p<br>Methods: 2 · 18 lines<br>Double-click to zoom in</html>",
                english(() -> MapTexts.tooltip(SampleMap.zones(), p)));
    }

    public void testTheLineOfTheSelection() {
        assertEquals("A.big(List<String>) · v(G): 23 > error 20 · 1,234 lines",
                english(() -> MapTexts.detail(coloring, BIG)));
        assertEquals("p · Methods: 2 · 18 lines",
                english(() -> MapTexts.detail(SampleMap.zones(), SampleMap.tree().groups().get(0))));
    }

    // What the map leaves out is said
    public void testTheLineOfTheMap() {
        final MapGroup root = SampleMap.tree();
        assertEquals("Methods: 3 · 24 lines", english(() -> MapTexts.summary(SampleMap.zones(), root, 0)));
        assertEquals("Methods: 3 · 24 lines · without code: 2 · and more",
                english(() -> MapTexts.summary(SampleMap.zones("and more"), root, 2)));
        assertEquals("Methods: 3 · 24 líneas · sin código: 2",
                spanish(() -> MapTexts.summary(SampleMap.zones(), root, 2)));
    }

    public void testWhatAScreenReaderSaysOfTheMap() {
        final MapGroup root = SampleMap.tree();
        assertEquals("Map by Cyclomatic complexity", english(() -> MapTexts.accessibleName(SampleMap.zones())));
        assertEquals("3 elements: 1 with errors, 0 with warnings",
                english(() -> MapTexts.accessibleDescription(SampleMap.zones(), root)));
        assertEquals("3 elements, colored from the lowest to the highest value",
                english(() -> MapTexts.accessibleDescription(SampleMap.scale(), root)));
        final MapGroup q = root.groups().get(1);
        assertEquals("1 element: 0 with errors, 0 with warnings",
                english(() -> MapTexts.accessibleDescription(SampleMap.zones(), q)));
        assertEquals("1 elemento, coloreado del valor más bajo al más alto",
                spanish(() -> MapTexts.accessibleDescription(SampleMap.scale(), q)));
    }

    public void testWhatAScreenReaderSaysOfTheNodeTheKeyboardIsOn() {
        final MapGroup root = SampleMap.tree();
        assertEquals("p.A.big(List<String>). v(G): 23 > error 20. 1,234 lines",
                english(() -> MapTexts.focusDescription(coloring, BIG)));
        assertEquals("p: 2 elements, 18 lines. Press Enter to zoom in.",
                english(() -> MapTexts.focusDescription(SampleMap.zones(), root.groups().get(0))));
        assertEquals("q: 1 elemento, 6 líneas. Pulsa Intro para entrar.",
                spanish(() -> MapTexts.focusDescription(SampleMap.zones(), root.groups().get(1))));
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
}
