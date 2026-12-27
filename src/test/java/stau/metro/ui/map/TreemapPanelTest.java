package stau.metro.ui.map;

import com.intellij.ide.ActivityTracker;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import javax.accessibility.AccessibleRole;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static stau.metro.testutil.Languages.english;

public class TreemapPanelTest extends BasePlatformTestCase {

    private final List<MapElement> asked = new ArrayList<>();
    private final List<MapElement> opened = new ArrayList<>();
    private final List<Point> warnings = new ArrayList<>();
    private final List<String> warned = new ArrayList<>();
    private final List<String> said = new ArrayList<>();
    private boolean focusShown;
    private final MapGroup root = SampleMap.tree();
    private TreemapPanel panel;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        panel = newPanel(true);
    }

    /// @param found whether the results table and the editor find the elements
    private TreemapPanel newPanel(boolean found) {
        return newPanel(new TreemapPanel.Actions(element -> {
            asked.add(element);
            return found;
        }, element -> {
            opened.add(element);
            return found;
        }, element -> null));
    }

    private TreemapPanel newPanel(TreemapPanel.Actions actions) {
        final TreemapPanel created = new TreemapPanel(SampleMap.zones(), new MapNavigation(root), actions) {
            @Override
            void sayMissing(Point at, String key) {
                warnings.add(at);
                warned.add(key);
            }

            @Override
            boolean isFocusShown() {
                return focusShown;
            }

            @Override
            void announce(String text) {
                said.add(text);
            }
        };
        created.setSize(600, 400);
        return created;
    }

    private Point center(MapElement element) {
        final MapLayout.Cell cell = panel.layoutNow().cellOf(element);
        assertNotNull(element.name(), cell);
        return new Point((int) (cell.x() + cell.width() / 2), (int) (cell.y() + cell.height() / 2));
    }

    private static double area(MapLayout.Cell cell) {
        return cell.width() * cell.height();
    }

    public void testEveryElementHasACellInsideThePanel() {
        final MapLayout layout = panel.layoutNow();
        final MapLayout.Cell big = layout.cellOf(SampleMap.BIG);
        final MapLayout.Cell ok = layout.cellOf(SampleMap.OK);
        final MapLayout.Cell none = layout.cellOf(SampleMap.NONE);
        for (MapLayout.Cell cell : List.of(big, ok, none)) {
            assertTrue(cell.x() >= 0 && cell.y() >= 0);
            assertTrue(cell.x() + cell.width() <= 600 + 1e-9 && cell.y() + cell.height() <= 400 + 1e-9);
        }
        // the packages are two full-height columns, so their titles take the same share of each, and only one of them
        // leaves the gap between the two
        final double gap = 2 * MapLayout.GROUP_GAP / 600;
        assertEquals(2.0, area(big) / area(ok), 1e-9);
        assertEquals(1.0, area(none) / area(ok), gap);
    }

    public void testTheLayoutIsComputedOncePerSize() {
        final MapLayout first = panel.layoutNow();
        assertSame(first, panel.layoutNow());
        panel.setSize(300, 200);
        assertNotSame(first, panel.layoutNow());
    }

    public void testPaintsEachRectangleInTheColorOfItsFill() {
        final BufferedImage image = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
        final Graphics2D graphics = image.createGraphics();
        try {
            panel.paint(graphics);
        } finally {
            graphics.dispose();
        }
        final Map<MapElement, MapFill> fills = Map.of(SampleMap.BIG, MapFill.ERROR, SampleMap.OK, MapFill.INSIDE,
                SampleMap.NONE, MapFill.NO_VALUE);
        for (Map.Entry<MapElement, MapFill> entry : fills.entrySet()) {
            final MapLayout.Cell cell = panel.layoutNow().cellOf(entry.getKey());
            final int x = (int) (cell.x() + cell.width() * 0.75);
            final int y = (int) (cell.y() + cell.height() * 0.75);
            assertEquals(entry.getKey().name(), MapPalette.color(entry.getValue()).getRGB() & 0xFFFFFF,
                    image.getRGB(x, y) & 0xFFFFFF);
        }
    }

    // The color alone does not say it to everybody
    public void testWhatIsBeyondTheErrorThresholdHasItsCornerMarked() {
        final BufferedImage image = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
        final Graphics2D graphics = image.createGraphics();
        try {
            panel.paint(graphics);
        } finally {
            graphics.dispose();
        }
        for (MapElement element : List.of(SampleMap.BIG, SampleMap.OK)) {
            final MapLayout.Cell cell = panel.layoutNow().cellOf(element);
            final int corner = image.getRGB((int) (cell.x() + cell.width()) - 3, (int) cell.y() + 2) & 0xFFFFFF;
            final int fill = MapPalette.color(SampleMap.zones().fillOf(element)).getRGB() & 0xFFFFFF;
            assertEquals(element.name(), element.equals(SampleMap.BIG), corner != fill);
        }
    }

    public void testTheTooltipIsTheOneOfWhatIsUnderTheMouse() {
        english(() -> {
            final Point big = center(SampleMap.BIG);
            assertEquals("<html>p.A.big()<br>v(G): 23<br>12 lines</html>", panel.tooltipAt(big.x, big.y));
            final String title = panel.tooltipAt(5, 5);      // the title of a package
            assertNotNull(title);
            assertTrue(title, title.startsWith("<html>p<br>"));
        });
    }

    public void testAClickSelectsTheRectangle() {
        final Point big = center(SampleMap.BIG);
        panel.click(big.x, big.y, 1);
        assertEquals(SampleMap.BIG, panel.selected());
        assertTrue(asked.isEmpty());
        panel.click(5, 5, 1);
        assertNull(panel.selected());
    }

    public void testTheSelectionSurvivesAResize() {
        final Point big = center(SampleMap.BIG);
        panel.click(big.x, big.y, 1);
        panel.setSize(300, 200);
        assertEquals(SampleMap.BIG, panel.selected());
    }

    public void testADoubleClickOpensTheCodeOfTheElement() {
        final Point big = center(SampleMap.BIG);
        panel.click(big.x, big.y, 1);
        panel.click(big.x, big.y, 2);
        assertEquals(List.of(SampleMap.BIG), opened);
        assertEquals(SampleMap.BIG, panel.selected());
        assertTrue(asked.isEmpty());
        assertTrue(warnings.isEmpty());
    }

    public void testADoubleClickOnAnElementWhoseCodeIsGoneWarns() {
        panel = newPanel(false);
        final Point big = center(SampleMap.BIG);
        panel.click(big.x, big.y, 2);
        assertEquals(List.of("ui.code.missing"), warned);
        panel.click(5, 5, 2);                           // the title of a package
        assertEquals(1, warnings.size());
    }

    public void testTheMapIsDescribedAndFocusable() {
        english(() -> {
            final TreemapPanel described = newPanel(true);
            assertEquals("Map by Cyclomatic complexity", described.getAccessibleContext().getAccessibleName());
            // macOS has no element for a panel, whose name nobody would hear
            assertEquals(AccessibleRole.CANVAS, described.getAccessibleContext().getAccessibleRole());
            assertEquals("3 elements: 1 with errors, 0 with warnings",
                    described.getAccessibleContext().getAccessibleDescription());
            assertTrue(described.isFocusable());
        });
    }

    /// Presses a key as the panel handles it
    ///
    /// @return whether the key was taken: bound to an action that is enabled
    private boolean press(String key) {
        final Object name = panel.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(key));
        final Action action = name == null ? null : panel.getActionMap().get(name);
        if (action == null || !action.isEnabled()) {
            return false;
        }
        action.actionPerformed(new java.awt.event.ActionEvent(panel, java.awt.event.ActionEvent.ACTION_PERFORMED, ""));
        return true;
    }

    private MapGroup group(String name) {
        return root.groups().stream().filter(group -> group.name().equals(name)).findFirst().orElseThrow();
    }

    /// Goes down with the keyboard to the largest element of package p
    private void downToTheElements() {
        assertTrue(press("RIGHT"));
        assertTrue(press("ENTER"));
        assertTrue(press("ENTER"));
    }

    public void testTheKeysAreBound() {
        for (String key : List.of("LEFT", "RIGHT", "UP", "DOWN", "KP_LEFT", "KP_RIGHT", "KP_UP", "KP_DOWN", "ENTER",
                "shift ENTER", "HOME", "END", "ESCAPE")) {
            final Object name = panel.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(key));
            assertNotNull(key, name);
            assertNotNull(key, panel.getActionMap().get(name));
        }
    }

    public void testTheMapGetsTheKeyboardOnTheLargestPackage() {
        assertNull(panel.focus());
        for (java.awt.event.FocusListener listener : panel.getFocusListeners()) {
            listener.focusGained(new java.awt.event.FocusEvent(panel, java.awt.event.FocusEvent.FOCUS_GAINED));
        }
        assertSame(group("p"), panel.focus());
        assertNull(panel.selected());
    }

    public void testTheArrowsMoveBetweenPackages() {
        assertTrue(press("RIGHT"));
        assertSame(group("p"), panel.focus());
        assertTrue(press("RIGHT"));
        assertSame(group("q"), panel.focus());
        assertTrue(press("LEFT"));
        assertSame(group("p"), panel.focus());
        assertTrue(press("END"));
        assertSame(group("q"), panel.focus());
        assertTrue(press("HOME"));
        assertSame(group("p"), panel.focus());
    }

    public void testEnterWalksDownAndEscapeBackUp() {
        final List<Integer> changes = new ArrayList<>();
        panel.addViewListener(() -> changes.add(panel.viewPath().size()));
        press("RIGHT");
        press("ENTER");
        assertEquals("p", panel.view().name());
        assertEquals("A.java", ((MapGroup) panel.focus()).name());
        press("ENTER");
        assertEquals("A.java", panel.view().name());
        assertEquals(SampleMap.BIG, panel.selected());

        assertTrue(press("RIGHT"));
        assertEquals(SampleMap.OK, panel.selected());
        assertTrue(press("HOME"));
        assertEquals(SampleMap.BIG, panel.selected());
        assertTrue(press("END"));
        assertEquals(SampleMap.OK, panel.selected());

        assertTrue(press("ESCAPE"));
        assertEquals("p", panel.view().name());
        assertNull(panel.selected());
        assertEquals("A.java", ((MapGroup) panel.focus()).name());
        assertTrue(press("ESCAPE"));
        assertSame(root, panel.view());
        assertSame(group("p"), panel.focus());
        assertEquals(List.of(2, 3, 2, 1), changes);
    }

    public void testEscapeIsNotTakenWhereTheWholeMapIsShown() {
        // so that it goes back to the editor, as in the rest of the results
        assertFalse(panel.canZoomOut());
        assertFalse(press("ESCAPE"));
        assertFalse(panel.zoomOut());
        press("RIGHT");
        press("ENTER");
        assertTrue(panel.canZoomOut());
        assertTrue(press("ESCAPE"));
        assertFalse(press("ESCAPE"));
    }

    public void testEnterOnAnElementOpensItsCode() {
        downToTheElements();
        assertTrue(press("ENTER"));
        assertEquals(List.of(SampleMap.BIG), opened);
        assertTrue(asked.isEmpty());
        assertTrue(warnings.isEmpty());
    }

    public void testShiftEnterSelectsTheElementInTheResultsTable() {
        downToTheElements();
        assertTrue(press("shift ENTER"));
        assertEquals(List.of(SampleMap.BIG), asked);
        assertTrue(opened.isEmpty());
    }

    public void testShiftEnterOnAGroupDoesNothing() {
        press("RIGHT");
        assertTrue(press("shift ENTER"));
        assertTrue(asked.isEmpty());
        assertEquals("", panel.view().name());
    }

    public void testEnterOnAnElementWhoseCodeIsGoneWarns() {
        panel = newPanel(false);
        downToTheElements();
        press("ENTER");
        assertEquals(List.of("ui.code.missing"), warned);
        press("shift ENTER");
        assertEquals(List.of("ui.code.missing", "charts.navigate.missing"), warned);
        final Point at = warnings.get(0);
        assertTrue(at.x > 0 && at.x < 600 && at.y > 0 && at.y < 400);
    }

    public void testADoubleClickOnTheTitleOfAPackageZoomsIntoIt() {
        final List<Integer> changes = new ArrayList<>();
        panel.addViewListener(() -> changes.add(panel.viewPath().size()));
        panel.click(5, 5, 2);
        assertEquals("p", panel.view().name());
        assertTrue(panel.canZoomOut());
        assertEquals(List.of(2), changes);
        assertTrue(opened.isEmpty());
        assertTrue(warnings.isEmpty());
        assertEquals("A.java", ((MapGroup) panel.focus()).name());
    }

    public void testAThirdClickDoesNothingMore() {
        panel.click(5, 5, 1);
        panel.click(5, 5, 2);
        assertEquals("p", panel.view().name());
        final MapNode focus = panel.focus();

        // the title of a file is under the pointer now
        panel.click(5, 5, 3);
        assertEquals("p", panel.view().name());
        assertSame(focus, panel.focus());

        final Point big = center(SampleMap.BIG);
        panel.click(big.x, big.y, 3);
        assertTrue(opened.isEmpty());
        assertNull(panel.selected());
    }

    public void testADoubleClickOnTheTitleOfAFileZoomsIntoItInOneStepFromTheTop() {
        final MapLayout.Box file = panel.layoutNow().root().boxes().get(0).boxes().get(0);
        assertEquals("A.java", file.group().name());
        panel.click((int) file.x() + 5, (int) file.y() + 5, 2);
        assertEquals("A.java", panel.view().name());
        assertEquals(3, panel.viewPath().size());
        assertTrue(press("ESCAPE"));
        assertEquals("p", panel.view().name());
    }

    public void testASingleClickOnATitleOnlyFocusesIt() {
        panel.click(5, 5, 1);
        assertSame(root, panel.view());
        assertSame(group("p"), panel.focus());
        assertNull(panel.selected());
    }

    public void testAClickOnAnElementOfTheGroupShownFocusesIt() {
        downToTheElements();
        final Point ok = center(SampleMap.OK);
        panel.click(ok.x, ok.y, 1);
        assertEquals(SampleMap.OK, panel.selected());
        assertEquals(SampleMap.OK, ((MapItem) panel.focus()).element());
        panel.click(-1, -1, 1);
        assertNull(panel.selected());
    }

    public void testAZoomedMapIsLaidOutAgain() {
        final MapLayout whole = panel.layoutNow();
        press("RIGHT");
        press("ENTER");
        final MapLayout zoomed = panel.layoutNow();
        assertNotSame(whole, zoomed);
        assertNull(zoomed.cellOf(SampleMap.NONE));
        assertNotNull(zoomed.cellOf(SampleMap.BIG));
        assertEquals(600, zoomed.root().width(), 1e-9);
        assertEquals(400, zoomed.root().height(), 1e-9);
    }

    public void testTheKeyboardIsDescribedToAScreenReader() {
        english(() -> {
            press("RIGHT");
            assertEquals("p: 2 elements, 18 lines. Press Enter to zoom in.",
                    panel.getAccessibleContext().getAccessibleDescription());
            press("ENTER");
            press("ENTER");
            assertEquals("p.A.big(). v(G): 23. 12 lines", panel.getAccessibleContext().getAccessibleDescription());
            press("ESCAPE");
            press("ESCAPE");
            press("ESCAPE");
            assertEquals("p: 2 elements, 18 lines. Press Enter to zoom in.",
                    panel.getAccessibleContext().getAccessibleDescription());
        });
    }

    public void testOtherColorsKeepTheMapAndTheSelection() {
        final Point big = center(SampleMap.BIG);
        panel.click(big.x, big.y, 1);
        final MapLayout before = panel.layoutNow();
        panel.show(SampleMap.scale(), panel.navigation());
        assertSame(before, panel.layoutNow());
        assertEquals(SampleMap.BIG, panel.selected());
        assertEquals(MapPalette.color(MapFill.STEP_5).getRGB() & 0xFFFFFF, pixel(big.x, big.y));
    }

    public void testAnotherMapKeepsTheSelectionOnlyIfItHasTheElement() {
        final Point big = center(SampleMap.BIG);
        panel.click(big.x, big.y, 1);
        panel.show(SampleMap.zones(), new MapNavigation(SampleMap.tree()));
        assertEquals(SampleMap.BIG, panel.selected());
        panel.show(SampleMap.zones(), new MapNavigation(SampleMap.tree().groups().get(1)));
        assertNull(panel.selected());
    }

    public void testTheMenuSelectsWhatIsUnderThePointer() {
        final Point big = center(SampleMap.BIG);
        final MapGroup file = group("p").groups().getFirst();
        assertEquals(List.of(group("p"), file), panel.selectForMenu(big.x, big.y));
        assertEquals(SampleMap.BIG, panel.selected());
        assertEquals(big, panel.menuPoint());
        assertEquals(List.of(group("p")), panel.selectForMenu(5, 5));
        assertNull(panel.selected());
    }

    // Asked for with the keyboard, the menu opens at the rectangle that has it and is of that one
    public void testTheMenuOfTheKeyboardIsOfTheGroupItIsOn() {
        press("RIGHT");
        assertEquals(List.of(group("p")), panel.selectForMenu(panel.menuPoint().x, panel.menuPoint().y));

        // too low for the titles, with the font of any system: at the point of the menu there is an element
        panel.setSize(600, 30);
        final Point at = panel.menuPoint();
        assertNotNull(panel.layoutNow().cellAt(at.x, at.y));
        assertEquals(List.of(group("p")), panel.selectForMenu(at.x, at.y));
        assertNull(panel.selected());
        assertSame(group("p"), panel.focus());
    }

    public void testTheMenuOfTheKeyboardIsOfTheElementItIsOn() {
        downToTheElements();
        press("RIGHT");
        final Point at = panel.menuPoint();
        assertEquals(center(SampleMap.OK), at);
        panel.selectForMenu(at.x, at.y);
        assertEquals(SampleMap.OK, panel.selected());
    }

    // The arrows change nothing that a screen reader follows by itself
    public void testAScreenReaderIsToldWhatTheKeyboardGoesTo() {
        english(() -> {
            focusShown = true;
            press("RIGHT");
            press("RIGHT");
            press("LEFT");
            press("ENTER");
            press("ENTER");
            press("RIGHT");
            press("ESCAPE");
            press("ESCAPE");
            assertEquals(List.of("p. Methods: 2 · 18 lines", "q. Methods: 1 · 6 lines", "p. Methods: 2 · 18 lines",
                    "p. A.java. Methods: 2 · 18 lines", "A.java. A.big(). v(G): 23. 12 lines",
                    "A.ok(). v(G): 4. 6 lines", "p. A.java. Methods: 2 · 18 lines",
                    "Whole map. p. Methods: 2 · 18 lines"), said);
        });
    }

    public void testAScreenReaderIsNotToldOfTheMapWhileTheKeyboardIsSomewhereElse() {
        final Point big = center(SampleMap.BIG);
        panel.click(big.x, big.y, 1);
        panel.zoomTo(group("p"));
        panel.zoomOut();
        assertEquals(List.of(), said);
    }

    public void testWhatIsBeyondTheWarningThresholdHasATriangleInItsCorner() {
        final Map<MapElement, MapFill> fills = Map.of(SampleMap.BIG, MapFill.WARNING, SampleMap.OK, MapFill.INSIDE,
                SampleMap.NONE, MapFill.NO_VALUE);
        panel.show(new MapColoring("Hot spots", "Methods", true, fills, SampleMap.legend(), element -> null,
                element -> List.of(), null), panel.navigation());
        for (MapElement element : List.of(SampleMap.BIG, SampleMap.OK)) {
            final MapLayout.Cell cell = panel.layoutNow().cellOf(element);
            final int fill = MapPalette.color(fills.get(element)).getRGB() & 0xFFFFFF;
            // the middle of the base of the triangle, over the gap of the rectangle and the inset
            assertEquals(element.name(), element.equals(SampleMap.BIG),
                    pixel((int) Math.round(cell.x() + cell.width()) - 1 - 3 - 3, (int) cell.y() + 3 + 3) != fill);
        }
    }

    public void testTheSelectionIsTold() {
        final List<MapNode> told = new ArrayList<>();
        panel.addSelectionListener(() -> told.add(panel.current()));
        final Point big = center(SampleMap.BIG);
        panel.click(big.x, big.y, 1);
        panel.click(5, 5, 1);
        assertEquals(SampleMap.BIG, ((MapItem) told.get(0)).element());
        assertSame(group("p"), told.get(1));
    }

    // The platform keeps the data of a component until the count changes: with that of the element selected before, the
    // menu of a right click would open the code of another class
    public void testTheActionsAskAgainForWhatIsSelected() {
        final Point big = center(SampleMap.BIG);
        final int before = ActivityTracker.getInstance().getCount();
        panel.selectForMenu(big.x, big.y);
        assertTrue(ActivityTracker.getInstance().getCount() > before);
    }

    private int pixel(int x, int y) {
        final BufferedImage image = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
        final Graphics2D graphics = image.createGraphics();
        try {
            panel.paint(graphics);
        } finally {
            graphics.dispose();
        }
        return image.getRGB(x, y) & 0xFFFFFF;
    }

    public void testTheFocusIsDrawnAsARingWhileThePanelHasTheKeyboard() {
        press("RIGHT");                                         // the package on the left, 0 to 450
        final int text = com.intellij.util.ui.UIUtil.getLabelForeground().getRGB() & 0xFFFFFF;
        final int background = com.intellij.util.ui.UIUtil.getPanelBackground().getRGB() & 0xFFFFFF;
        focusShown = false;
        assertTrue(pixel(1, 200) != text);
        focusShown = true;
        assertEquals(text, pixel(0, 200));
        assertEquals(text, pixel(1, 200));
        assertEquals(background, pixel(2, 200));
        assertEquals(background, pixel(3, 200));
        assertEquals(text, pixel(224, 1));
    }

    public void testTheLegendOfZonesNamesEachOne() {
        final List<String> texts = Arrays.stream(new LegendPanel(SampleMap.legend()).getComponents())
                .map(label -> ((JLabel) label).getText()).toList();
        assertEquals(List.of("OK", "Warning > 10", "Error > 20"), texts);
    }

    public void testTheLegendOfAScaleHasItsRealEnds() {
        final Component[] labels = new LegendPanel(SampleMap.scale().legend()).getComponents();
        assertEquals("4", ((JLabel) labels[0]).getText());
        assertEquals("23", ((JLabel) labels[labels.length - 1]).getText());
        assertEquals(4, labels.length);         // and the two steps used between them
    }
}
