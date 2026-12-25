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

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import static stau.metro.testutil.Languages.english;

public class TreemapPanelTest extends BasePlatformTestCase {

    private static final List<Limit> CC_LIMITS = List.of(
            new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10, Source.REFERENCE),
            new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE));

    private final List<String> asked = new ArrayList<>();
    private final List<String> opened = new ArrayList<>();
    private final List<Point> warnings = new ArrayList<>();
    private final List<String> warned = new ArrayList<>();
    private boolean focusShown;
    private ChartData data;
    private MapGroup root;
    private TreemapPanel panel;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        final List<ChartElement> elements = List.of(
                new ChartElement("p.A.big()", 23.0, null, Severity.ERROR, Severity.NONE),
                new ChartElement("p.A.ok()", 4.0, null, Severity.OK, Severity.NONE),
                new ChartElement("q.B.none()", null, null, Severity.NONE, Severity.NONE));
        data = new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE, CC_LIMITS, false,
                elements);
        final Map<String, CodeSpan> spans = new HashMap<>();
        spans.put("p.A.big()", new CodeSpan("p", "/src/p/A.java", 0, 100, 12));
        spans.put("p.A.ok()", new CodeSpan("p", "/src/p/A.java", 200, 300, 6));
        spans.put("q.B.none()", new CodeSpan("q", "/src/q/B.java", 0, 100, 6));
        root = MapGroup.of(MetricLevel.METHOD, true, elements, spans);
        panel = newPanel(name -> {
            asked.add(name);
            return true;
        });
    }

    private TreemapPanel newPanel(Predicate<String> navigator) {
        return newPanel(navigator, name -> {
            opened.add(name);
            return true;
        });
    }

    private TreemapPanel newPanel(Predicate<String> navigator, Predicate<String> opener) {
        final TreemapPanel created = new TreemapPanel(data, root, navigator, opener) {
            @Override
            void sayMissing(Point at, String key) {
                warnings.add(at);
                warned.add(key);
            }

            @Override
            boolean isFocusShown() {
                return focusShown;
            }
        };
        created.setSize(600, 400);
        return created;
    }

    private Point centre(String name) {
        final MapLayout.Cell cell = panel.layoutNow().cellOf(name);
        assertNotNull(name, cell);
        return new Point((int) (cell.x() + cell.width() / 2), (int) (cell.y() + cell.height() / 2));
    }

    private static double area(MapLayout.Cell cell) {
        return cell.width() * cell.height();
    }

    public void testEveryElementHasACellInsideThePanel() {
        final MapLayout layout = panel.layoutNow();
        final MapLayout.Cell big = layout.cellOf("p.A.big()");
        final MapLayout.Cell ok = layout.cellOf("p.A.ok()");
        final MapLayout.Cell none = layout.cellOf("q.B.none()");
        for (MapLayout.Cell cell : List.of(big, ok, none)) {
            assertTrue(cell.x() >= 0 && cell.y() >= 0);
            assertTrue(cell.x() + cell.width() <= 600 + 1e-9 && cell.y() + cell.height() <= 400 + 1e-9);
        }
        // the packages are two full-height columns, so their titles take the same share of each
        assertEquals(2.0, area(big) / area(ok), 1e-9);
        assertEquals(1.0, area(none) / area(ok), 1e-9);
    }

    public void testTheLayoutIsComputedOncePerSize() {
        final MapLayout first = panel.layoutNow();
        assertSame(first, panel.layoutNow());
        panel.setSize(300, 200);
        assertNotSame(first, panel.layoutNow());
    }

    public void testPaintsEachRectangleInTheColourOfItsFill() {
        final BufferedImage image = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
        final Graphics2D graphics = image.createGraphics();
        try {
            panel.paint(graphics);
        } finally {
            graphics.dispose();
        }
        final Map<String, MapFill> fills = Map.of("p.A.big()", MapFill.ERROR, "p.A.ok()", MapFill.INSIDE,
                "q.B.none()", MapFill.NO_VALUE);
        for (Map.Entry<String, MapFill> entry : fills.entrySet()) {
            final MapLayout.Cell cell = panel.layoutNow().cellOf(entry.getKey());
            final int x = (int) (cell.x() + cell.width() * 0.75);
            final int y = (int) (cell.y() + cell.height() * 0.75);
            assertEquals(entry.getKey(), ChartTheme.color(entry.getValue()).getRGB() & 0xFFFFFF,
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
        for (String name : List.of("p.A.big()", "p.A.ok()")) {
            final MapLayout.Cell cell = panel.layoutNow().cellOf(name);
            final int corner = image.getRGB((int) (cell.x() + cell.width()) - 3, (int) cell.y() + 2) & 0xFFFFFF;
            final int fill = ChartTheme.color(cell.item().fill()).getRGB() & 0xFFFFFF;
            assertEquals(name, name.equals("p.A.big()"), corner != fill);
        }
    }

    // The start of a name says more than nothing; one that fits is whole
    public void testANameThatDoesNotFitIsCutWithAnEllipsis() {
        final FontMetrics metrics = panel.getFontMetrics(panel.getFont());
        assertEquals("CollectionUtils",
                TreemapPanel.cutEnd("CollectionUtils", metrics.stringWidth("CollectionUtils"), metrics));
        final String cut = TreemapPanel.cutEnd("CollectionUtils", metrics.stringWidth("Collection"), metrics);
        assertTrue(cut, cut.startsWith("Coll") && cut.endsWith("…"));
        assertTrue(metrics.stringWidth(cut) <= metrics.stringWidth("Collection"));
        assertEquals("", TreemapPanel.cutEnd("CollectionUtils", 2, metrics));
    }

    public void testTheTooltipIsTheOneOfTheElementUnderTheMouse() {
        english(() -> {
            final Point big = centre("p.A.big()");
            assertEquals(MapTexts.tooltip(data, panel.layoutNow().cellOf("p.A.big()").item()),
                    panel.tooltipAt(big.x, big.y));
            assertTrue(panel.tooltipAt(big.x, big.y).contains("23 &gt; error 20"));
            assertEquals("<html>p</html>", panel.tooltipAt(5, 5));          // the title of a package, which may be cut
        });
    }

    public void testAClickSelectsTheRectangle() {
        final Point big = centre("p.A.big()");
        panel.click(big.x, big.y, 1);
        assertEquals("p.A.big()", panel.selected());
        assertTrue(asked.isEmpty());
        panel.click(5, 5, 1);
        assertNull(panel.selected());
    }

    public void testTheSelectionSurvivesAResize() {
        final Point big = centre("p.A.big()");
        panel.click(big.x, big.y, 1);
        panel.setSize(300, 200);
        assertEquals("p.A.big()", panel.selected());
    }

    public void testADoubleClickAsksTheResultsTableForTheElement() {
        final Point big = centre("p.A.big()");
        panel.click(big.x, big.y, 2);
        assertEquals(List.of("p.A.big()"), asked);
        assertTrue(warnings.isEmpty());
    }

    public void testADoubleClickOnAnElementThatIsGoneWarns() {
        panel = newPanel(name -> false);
        final Point big = centre("p.A.big()");
        panel.click(big.x, big.y, 2);
        assertEquals(1, warnings.size());
        panel.click(5, 5, 2);                           // the title of a package
        assertEquals(1, warnings.size());
    }

    public void testTheMapIsDescribedAndFocusable() {
        english(() -> {
            final TreemapPanel described = newPanel(name -> true);
            assertEquals("Map of Cyclomatic Complexity", described.getAccessibleContext().getAccessibleName());
            assertEquals("3 elements: 1 beyond the error threshold, 0 beyond the warning threshold",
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
        assertEquals("p.A.big()", panel.selected());

        assertTrue(press("RIGHT"));
        assertEquals("p.A.ok()", panel.selected());
        assertTrue(press("HOME"));
        assertEquals("p.A.big()", panel.selected());
        assertTrue(press("END"));
        assertEquals("p.A.ok()", panel.selected());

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
        // so that it reaches the dialog and closes it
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
        assertEquals(List.of("p.A.big()"), opened);
        assertTrue(asked.isEmpty());
        assertTrue(warnings.isEmpty());
    }

    public void testShiftEnterSelectsTheElementInTheResultsTable() {
        downToTheElements();
        assertTrue(press("shift ENTER"));
        assertEquals(List.of("p.A.big()"), asked);
        assertTrue(opened.isEmpty());
    }

    public void testShiftEnterOnAGroupDoesNothing() {
        press("RIGHT");
        assertTrue(press("shift ENTER"));
        assertTrue(asked.isEmpty());
        assertEquals("", panel.view().name());
    }

    public void testEnterOnAnElementWhoseCodeIsGoneWarns() {
        panel = newPanel(name -> false, name -> false);
        downToTheElements();
        press("ENTER");
        assertEquals(List.of("charts.map.code.missing"), warned);
        press("shift ENTER");
        assertEquals(List.of("charts.map.code.missing", "charts.navigate.missing"), warned);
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
        assertTrue(asked.isEmpty());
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

        final Point big = centre("p.A.big()");
        panel.click(big.x, big.y, 3);
        assertTrue(asked.isEmpty());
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
        final Point ok = centre("p.A.ok()");
        panel.click(ok.x, ok.y, 1);
        assertEquals("p.A.ok()", panel.selected());
        assertEquals("p.A.ok()", ((MapItem) panel.focus()).element().name());
        panel.click(-1, -1, 1);
        assertNull(panel.selected());
    }

    public void testAZoomedMapIsLaidOutAgain() {
        final MapLayout whole = panel.layoutNow();
        press("RIGHT");
        press("ENTER");
        final MapLayout zoomed = panel.layoutNow();
        assertNotSame(whole, zoomed);
        assertNull(zoomed.cellOf("q.B.none()"));
        assertNotNull(zoomed.cellOf("p.A.big()"));
        assertEquals(600, zoomed.root().width(), 1e-9);
        assertEquals(400, zoomed.root().height(), 1e-9);
    }

    public void testTheKeyboardIsDescribedToAScreenReader() {
        english(() -> {
            assertEquals("3 elements: 1 beyond the error threshold, 0 beyond the warning threshold",
                    panel.getAccessibleContext().getAccessibleDescription());
            press("RIGHT");
            assertEquals(MapTexts.focusDescription(data, group("p")),
                    panel.getAccessibleContext().getAccessibleDescription());
            press("ENTER");
            press("ENTER");
            final String element = panel.getAccessibleContext().getAccessibleDescription();
            assertTrue(element, element.contains("p.A.big()"));
            assertTrue(element, element.contains("23 > error 20"));
            press("ESCAPE");
            press("ESCAPE");
            press("ESCAPE");
            assertEquals(MapTexts.focusDescription(data, group("p")),
                    panel.getAccessibleContext().getAccessibleDescription());
        });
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

    public void testTheLegendHasOneLabelPerEntry() {
        final JComponent legend =
                english(() -> TreemapPanel.legend(MapTexts.legend(true, Set.of(MapFill.INSIDE)), true));
        final List<String> texts = new ArrayList<>();
        for (Component child : legend.getComponents()) {
            final JLabel label = (JLabel) child;
            assertNotNull(label.getIcon());
            texts.add(label.getText());
        }
        assertEquals(List.of("OK", "Warning", "Error"), texts);
    }
}
