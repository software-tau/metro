package stau.metro.ui.map;

import junit.framework.TestCase;
import stau.metro.core.MetricLevel;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MapGroupTest extends TestCase {

    private static CodeSpan span(String pkg, String path, int start, int end, int lines) {
        return new CodeSpan(pkg, path, start, end, lines);
    }

    private static List<String> elements(String... names) {
        return List.of(names);
    }

    // Methods are grouped by their file, as in the map of a metric of methods
    private static MapGroup group(MetricLevel level, List<String> names, Map<String, CodeSpan> spans) {
        final Map<MapElement, CodeSpan> byElement = new HashMap<>();
        spans.forEach((name, span) -> byElement.put(new MapElement(level, name), span));
        return MapGroup.of(names.stream().map(name -> new MapElement(level, name)).toList(), byElement,
                level == MetricLevel.METHOD);
    }

    private static List<String> names(List<MapGroup> groups) {
        return groups.stream().map(MapGroup::name).toList();
    }

    private static List<String> shortNames(List<MapItem> items) {
        return items.stream().map(MapItem::shortName).toList();
    }

    private static List<Integer> lines(List<MapItem> items) {
        return items.stream().map(MapItem::lines).toList();
    }

    public void testClassesGroupByPackage() {
        final Map<String, CodeSpan> spans = new HashMap<>();
        spans.put("p.A", span("p", "/src/p/A.java", 20, 200, 10));
        spans.put("p.A.B", span("p", "/src/p/A.java", 120, 180, 3));
        spans.put("q.C", span("q", "/src/q/C.java", 0, 50, 5));
        final MapGroup root = group(MetricLevel.CLASS, elements("p.A", "p.A.B", "q.C", "p.Gone"), spans);
        assertEquals("", root.name());
        assertEquals(15, root.lines());
        assertEquals(List.of("p", "q"), names(root.groups()));
        final MapGroup p = root.groups().get(0);
        assertEquals(10, p.lines());
        assertTrue(p.groups().isEmpty());
        assertEquals(List.of("A", "A.B"), shortNames(p.items()));
        assertEquals(List.of(7, 3), lines(p.items()));          // A without its nested class
        assertEquals(3, root.allItems().size());                // p.Gone is not in the map
    }

    public void testFilesOfTheSameNameInDifferentRootsAreDifferentGroups() {
        final Map<String, CodeSpan> spans = new HashMap<>();
        spans.put("p.UtilsKt.main()", span("p", "/m/src/main/kotlin/p/Utils.kt", 10, 60, 4));
        spans.put("p.UtilsKt.test()", span("p", "/m/src/test/kotlin/p/Utils.kt", 10, 60, 3));
        spans.put("p.A.m()", span("p", "/m/src/main/kotlin/p/A.kt", 10, 60, 2));
        final MapGroup root = group(MetricLevel.METHOD,
                elements("p.UtilsKt.main()", "p.UtilsKt.test()", "p.A.m()"), spans);
        final MapGroup p = root.groups().get(0);
        assertEquals(List.of("Utils.kt", "Utils.kt", "A.kt"), names(p.groups()));
        assertEquals(List.of("UtilsKt.main()"), shortNames(p.groups().get(0).items()));
        assertEquals(List.of("UtilsKt.test()"), shortNames(p.groups().get(1).items()));
        assertEquals(4, p.groups().get(0).lines());
        assertEquals(3, p.groups().get(1).lines());
        assertEquals("main/kotlin", p.groups().get(0).qualifier());
        assertEquals("test/kotlin", p.groups().get(1).qualifier());
        assertEquals("", p.groups().get(2).qualifier());
        assertEquals("Utils.kt (main/kotlin)", MapTexts.groupTitle(p.groups().get(0)));
    }

    public void testMethodsGroupByPackageAndFile() {
        final Map<String, CodeSpan> spans = new HashMap<>();
        spans.put("p.A.m()", span("p", "/src/p/A.java", 10, 60, 4));
        spans.put("p.A.B.n()", span("p", "/src/p/A.java", 80, 90, 1));
        spans.put("p.KKt.top()", span("p", "/src/p/K.kt", 10, 40, 3));
        spans.put("p.C.f()", span("p", "/src/p/K.kt", 50, 60, 1));
        final MapGroup root = group(MetricLevel.METHOD,
                elements("p.A.m()", "p.A.B.n()", "p.KKt.top()", "p.C.f()"), spans);
        assertEquals(List.of("p"), names(root.groups()));
        final MapGroup p = root.groups().get(0);
        assertTrue(p.items().isEmpty());
        assertEquals(List.of("A.java", "K.kt"), names(p.groups()));
        assertEquals(5, p.groups().get(0).lines());
        assertEquals(List.of("A.m()", "A.B.n()"), shortNames(p.groups().get(0).items()));
        assertEquals(List.of("KKt.top()", "C.f()"), shortNames(p.groups().get(1).items()));
    }

    public void testInterfacesGroupLikeClasses() {
        final Map<String, CodeSpan> spans = new HashMap<>();
        spans.put("p.I", span("p", "/src/p/I.java", 0, 50, 4));
        spans.put("q.J", span("q", "/src/q/J.java", 0, 50, 2));
        final MapGroup root = group(MetricLevel.INTERFACE, elements("p.I", "q.J"), spans);
        assertEquals(List.of("p", "q"), names(root.groups()));
        for (MapGroup group : root.groups()) {
            assertTrue(group.groups().isEmpty());
            assertEquals(1, group.items().size());
        }
    }

    public void testTheDefaultPackageIsAGroupWithoutAName() {
        final MapGroup root = group(MetricLevel.CLASS, elements("A"),
                Map.of("A", span("", "/src/A.java", 0, 50, 4)));
        assertEquals(List.of(""), names(root.groups()));
        assertEquals(List.of("A"), shortNames(root.groups().get(0).items()));
    }

    public void testEqualSizesGoByName() {
        final Map<String, CodeSpan> spans = new HashMap<>();
        spans.put("q.B", span("q", "/src/q/B.java", 0, 50, 5));
        spans.put("p.A", span("p", "/src/p/A.java", 0, 50, 5));
        spans.put("r.Y", span("r", "/src/r/Y.java", 0, 50, 3));
        spans.put("r.X", span("r", "/src/r/X.java", 0, 50, 3));
        final MapGroup root = group(MetricLevel.CLASS, elements("q.B", "p.A", "r.Y", "r.X"), spans);
        assertEquals(List.of("r", "p", "q"), names(root.groups()));
        assertEquals(List.of("X", "Y"), shortNames(root.groups().get(0).items()));
    }

    // A class and a package-level function may share their name
    public void testElementsOfDifferentLevelsAreTogether() {
        final MapElement type = new MapElement(MetricLevel.CLASS, "p.A");
        final MapElement function = new MapElement(MetricLevel.METHOD, "p.K.f()");
        final MapGroup root = MapGroup.of(List.of(type, function),
                Map.of(type, span("p", "/src/p/A.java", 0, 50, 5),
                        function, span("p", "/src/p/K.kt", 0, 50, 7)), false);
        assertEquals(List.of("K.f()", "A"), shortNames(root.groups().get(0).items()));
        assertEquals(2, root.itemCount());
    }
}
