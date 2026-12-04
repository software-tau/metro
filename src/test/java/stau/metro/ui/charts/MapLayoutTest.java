package stau.metro.ui.charts;

import junit.framework.TestCase;
import stau.metro.thresholds.Severity;
import stau.metro.ui.results.ChartElement;

import java.util.ArrayList;
import java.util.List;

public class MapLayoutTest extends TestCase {

    private static final double TOLERANCE = 1e-9;

    private static MapItem item(String name, int lines) {
        return new MapItem(new ChartElement(name, 1.0, null, Severity.NONE, Severity.NONE), name, lines, MapFill.Q1);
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
        assertBox(layout.root().boxes().get(0), 0, 0, 450, 400, true);       // p
        assertBox(layout.root().boxes().get(1), 450, 0, 150, 400, true);     // q
        assertCell(layout.cellOf("a"), 0, 20, 300, 380);
        assertCell(layout.cellOf("b"), 300, 20, 150, 380);
        assertCell(layout.cellOf("c"), 450, 20, 150, 380);
        assertFalse(layout.root().titled());
    }

    public void testPackagesFilesAndTheirItems() {
        final MapLayout layout = MapLayout.of(files(), 600, 400, 20);
        final MapLayout.Box p = layout.root().boxes().get(0);
        assertBox(p, 0, 0, 600, 400, true);
        assertBox(p.boxes().get(0), 0, 20, 450, 380, true);                  // A.java
        assertBox(p.boxes().get(1), 450, 20, 150, 380, true);                // K.kt
        assertCell(layout.cellOf("a"), 0, 40, 300, 360);
        assertCell(layout.cellOf("b"), 300, 40, 150, 360);
        assertCell(layout.cellOf("c"), 450, 40, 150, 360);
    }

    public void testAGroupTooSmallForATitleHasNone() {
        final MapLayout layout = MapLayout.of(packages(), 600, 40, 20);
        assertBox(layout.root().boxes().get(0), 0, 0, 450, 40, false);
        assertCell(layout.cellOf("a"), 0, 0, 300, 40);
        assertCell(layout.cellOf("b"), 300, 0, 150, 40);
    }

    public void testTheCellAtAPoint() {
        final MapLayout layout = MapLayout.of(files(), 600, 400, 20);
        assertEquals("a", layout.cellAt(100, 200).item().element().name());
        assertEquals("c", layout.cellAt(599, 399).item().element().name());
        assertNull(layout.cellAt(100, 10));      // the title of the package
        assertNull(layout.cellAt(100, 30));      // the title of the file
        assertNull(layout.cellAt(-1, 5));
        assertNull(layout.cellAt(600, 400));
        assertNull(layout.cellOf("gone"));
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

    public void testNoTitleWhereAGroupIsTooSmallForOne() {
        final MapLayout layout = MapLayout.of(packages(), 600, 40, 20);
        assertNull(layout.titleAt(100, 5));
    }

    public void testTheRectangleOfANode() {
        final MapGroup packages = packages();
        final MapLayout layout = MapLayout.of(packages, 600, 400, 20);
        final MapGroup p = packages.groups().get(0);
        final MapItem a = p.items().get(0);
        assertEquals(new MapLayout.Rect(0, 0, 450, 400), layout.rectOf(p));
        assertEquals(new MapLayout.Rect(0, 20, 300, 380), layout.rectOf(a));
        assertEquals(new MapLayout.Rect(0, 0, 600, 400), layout.rectOf(packages));
        assertEquals(225, layout.rectOf(p).centreX(), TOLERANCE);
        assertEquals(200, layout.rectOf(p).centreY(), TOLERANCE);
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
            final MapLayout.Cell cell = layout.cellOf("e" + i);
            assertNotNull("e" + i, cell);
            assertTrue("e" + i, cell.width() > 0 && cell.height() > 0);
            assertTrue("e" + i, cell.x() >= -TOLERANCE && cell.x() + cell.width() <= 760 + 1e-6);
            assertTrue("e" + i, cell.y() >= -TOLERANCE && cell.y() + cell.height() <= 520 + 1e-6);
        }
        for (int i = 0; i < total; i += total / 100) {
            final MapLayout.Cell cell = layout.cellOf("e" + i);
            assertSame("e" + i, cell,
                    layout.cellAt(cell.x() + cell.width() / 2, cell.y() + cell.height() / 2));
        }
    }
}
