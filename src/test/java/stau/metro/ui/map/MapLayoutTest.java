package stau.metro.ui.map;

import junit.framework.TestCase;
import stau.metro.core.MetricLevel;

import java.util.ArrayList;
import java.util.List;

public class MapLayoutTest extends TestCase {

    private static final double TOLERANCE = 1e-9;

    private static MapItem item(String name, int lines) {
        return new MapItem(new MapElement(MetricLevel.METHOD, name), name, lines);
    }

    private static MapElement element(String name) {
        return new MapElement(MetricLevel.METHOD, name);
    }

    private static MapGroup leaf(String name, MapItem... items) {
        long lines = 0;
        for (MapItem item : items) {
            lines += item.lines();
        }
        return new MapGroup(name, List.of(), List.of(items), lines);
    }

    private static MapGroup parent(String name, MapGroup... groups) {
        long lines = 0;
        for (MapGroup group : groups) {
            lines += group.lines();
        }
        return new MapGroup(name, List.of(groups), List.of(), lines);
    }

    /// root > p (a, b) and q (c)
    private static MapGroup packages() {
        return parent("", leaf("p", item("a", 12), item("b", 6)), leaf("q", item("c", 6)));
    }

    /// root > p > A.java (a, b) and K.kt (c)
    private static MapGroup files() {
        return parent("", parent("p", leaf("A.java", item("a", 12), item("b", 6)), leaf("K.kt", item("c", 6))));
    }

    private static void assertBox(MapLayout.Box box, double x, double y, double w, double h, boolean titled) {
        assertEquals("x", x, box.x(), TOLERANCE);
        assertEquals("y", y, box.y(), TOLERANCE);
        assertEquals("width", w, box.width(), TOLERANCE);
        assertEquals("height", h, box.height(), TOLERANCE);
        assertEquals("titled", titled, box.titled());
    }

    private static void assertCell(MapLayout.Cell cell, double x, double y, double w, double h) {
        assertNotNull(cell);
        assertEquals("x", x, cell.x(), TOLERANCE);
        assertEquals("y", y, cell.y(), TOLERANCE);
        assertEquals("width", w, cell.width(), TOLERANCE);
        assertEquals("height", h, cell.height(), TOLERANCE);
    }

    public void testPackagesAndTheirItems() {
        final MapLayout layout = MapLayout.of(packages(), 600, 400, 20);
        assertBox(layout.root().boxes().get(0), 0, 0, 448, 400, true);       // p, and the gap up to q
        assertBox(layout.root().boxes().get(1), 450, 0, 150, 400, true);     // q
        assertCell(layout.cellOf(element("a")), 0, 20, 448 * 2 / 3.0, 380);
        assertCell(layout.cellOf(element("b")), 448 * 2 / 3.0, 20, 448 / 3.0, 380);
        assertCell(layout.cellOf(element("c")), 450, 20, 150, 380);
        assertFalse(layout.root().titled());
    }

    public void testPackagesFilesAndTheirItems() {
        final MapLayout layout = MapLayout.of(files(), 600, 400, 20);
        final MapLayout.Box p = layout.root().boxes().get(0);
        assertBox(p, 0, 0, 600, 400, true);
        assertBox(p.boxes().get(0), 0, 20, 448, 380, true);                  // A.java
        assertBox(p.boxes().get(1), 450, 20, 150, 380, true);                // K.kt
        assertCell(layout.cellOf(element("a")), 0, 40, 448 * 2 / 3.0, 360);
        assertCell(layout.cellOf(element("b")), 448 * 2 / 3.0, 40, 448 / 3.0, 360);
        assertCell(layout.cellOf(element("c")), 450, 40, 150, 360);
    }

    public void testAGroupTooSmallForATitleHasNone() {
        final MapLayout layout = MapLayout.of(packages(), 600, 40, 20);
        assertBox(layout.root().boxes().get(0), 0, 0, 448, 40, false);
        assertCell(layout.cellOf(element("a")), 0, 0, 448 * 2 / 3.0, 40);
        assertCell(layout.cellOf(element("b")), 448 * 2 / 3.0, 0, 448 / 3.0, 40);
    }

    // The packages at the end of a map are small, and the ones that nobody knows by heart
    public void testASmallGroupHasATitleWhereItCanSaySomething() {
        assertTrue(MapLayout.of(packages(), 600, 41, 20).root().boxes().get(0).titled());
        assertTrue(MapLayout.of(packages(), 200, 41, 20).root().boxes().get(1).titled());      // 50 wide
        assertFalse(MapLayout.of(packages(), 196, 41, 20).root().boxes().get(1).titled());
    }

    // The gap would leave little of it
    public void testASmallGroupHasNoGap() {
        final MapLayout layout = MapLayout.of(packages(), 48, 40, 20);
        assertBox(layout.root().boxes().get(0), 0, 0, 36, 40, false);
        assertBox(layout.root().boxes().get(1), 36, 0, 12, 40, false);
    }

    public void testTheGapBetweenTwoGroupsIsOfNone() {
        final MapLayout layout = MapLayout.of(packages(), 600, 400, 20);
        assertNull(layout.cellAt(449, 200));
        assertEquals(List.of(), layout.groupsAt(449, 200));
    }

    public void testTheCellAtAPoint() {
        final MapLayout layout = MapLayout.of(files(), 600, 400, 20);
        assertEquals("a", layout.cellAt(100, 200).item().element().name());
        assertEquals("c", layout.cellAt(599, 399).item().element().name());
        assertNull(layout.cellAt(100, 10));      // the title of the package
        assertNull(layout.cellAt(100, 30));      // the title of the file
        assertNull(layout.cellAt(-1, 5));
        assertNull(layout.cellAt(600, 400));
        assertNull(layout.cellOf(element("gone")));
    }

    public void testTheTitleAtAPoint() {
        final MapGroup files = files();
        final MapLayout layout = MapLayout.of(files, 600, 400, 20);
        final MapLayout.Box p = layout.root().boxes().get(0);
        assertSame(p, layout.titleAt(100, 10));
        assertSame(p.boxes().get(0), layout.titleAt(100, 30));
        assertSame(p.boxes().get(1), layout.titleAt(500, 30));
        assertNull(layout.titleAt(100, 200));    // a cell
        assertNull(layout.titleAt(-1, 5));
        assertNull(layout.titleAt(600, 400));
        assertSame(files.groups().get(0), layout.titleAt(100, 10).group());
    }

    public void testTheGroupsAtAPointGoFromTheOuterToTheInner() {
        final MapGroup files = files();
        final MapLayout layout = MapLayout.of(files, 600, 400, 20);
        final MapGroup p = files.groups().get(0);
        assertEquals(List.of(p, p.groups().get(0)), layout.groupsAt(100, 200));
        assertEquals(List.of(p), layout.groupsAt(100, 10));
        assertEquals(List.of(), layout.groupsAt(-1, 5));
    }

    public void testNoTitleWhereAGroupIsTooSmallForOne() {
        final MapLayout layout = MapLayout.of(packages(), 600, 40, 20);
        assertNull(layout.titleAt(100, 5));
    }

    public void testTheRectangleOfANode() {
        final MapGroup packages = packages();
        final MapLayout layout = MapLayout.of(packages, 600, 400, 20);
        final MapGroup p = packages.groups().get(0);
        final MapItem a = p.items().get(0);
        assertEquals(new MapLayout.Rect(0, 0, 448, 400), layout.rectOf(p));
        final MapLayout.Cell cell = layout.cellOf(a.element());
        assertEquals(new MapLayout.Rect(cell.x(), cell.y(), cell.width(), cell.height()), layout.rectOf(a));
        assertEquals(new MapLayout.Rect(0, 0, 600, 400), layout.rectOf(packages));
        assertEquals(224, layout.rectOf(p).centerX(), TOLERANCE);
        assertEquals(200, layout.rectOf(p).centerY(), TOLERANCE);
    }

    public void testANodeOfAnotherMapHasNoRectangle() {
        final MapLayout layout = MapLayout.of(packages(), 600, 400, 20);
        assertNull(layout.rectOf(packages().groups().get(0)));
        assertNull(layout.rectOf(item("a", 12)));
    }

    public void testFortyThousandItems() {
        final int total = 40_070;
        final List<MapGroup> packages = new ArrayList<>();
        int next = 0;
        for (int p = 0; p < 300; p++) {
            final List<MapGroup> files = new ArrayList<>();
            for (int f = 0; f < 10; f++) {
                final int file = p * 10 + f;
                final int end = (int) ((long) total * (file + 1) / 3000);
                final List<MapItem> items = new ArrayList<>();
                long lines = 0;
                for (; next < end; next++) {
                    final MapItem item = item("e" + next, next * 37 % 300 + 1);
                    items.add(item);
                    lines += item.lines();
                }
                files.add(new MapGroup("F" + f + ".java", List.of(), items, lines));
            }
            packages.add(new MapGroup("p" + p, files, List.of(),
                    files.stream().mapToLong(MapGroup::lines).sum()));
        }
        final MapGroup root = new MapGroup("", packages, List.of(),
                packages.stream().mapToLong(MapGroup::lines).sum());
        assertEquals(total, root.allItems().size());

        final MapLayout layout = MapLayout.of(root, 760, 520, 16);
        for (int i = 0; i < total; i++) {
            final MapLayout.Cell cell = layout.cellOf(element("e" + i));
            assertNotNull("e" + i, cell);
            assertTrue("e" + i, cell.width() > 0 && cell.height() > 0);
            assertTrue("e" + i, cell.x() >= -TOLERANCE && cell.x() + cell.width() <= 760 + 1e-6);
            assertTrue("e" + i, cell.y() >= -TOLERANCE && cell.y() + cell.height() <= 520 + 1e-6);
        }
        for (int i = 0; i < total; i += total / 100) {
            final MapLayout.Cell cell = layout.cellOf(element("e" + i));
            assertSame("e" + i, cell,
                    layout.cellAt(cell.x() + cell.width() / 2, cell.y() + cell.height() / 2));
        }
    }
}
