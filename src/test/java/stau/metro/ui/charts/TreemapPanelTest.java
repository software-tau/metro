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
    private final List<Point> warnings = new ArrayList<>();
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
        final TreemapPanel created = new TreemapPanel(data, root, navigator) {
            @Override
            void sayMissing(Point at) {
                warnings.add(at);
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

    public void testTheTooltipIsTheOneOfTheElementUnderTheMouse() {
        english(() -> {
            final Point big = centre("p.A.big()");
            assertEquals(MapTexts.tooltip(data, panel.layoutNow().cellOf("p.A.big()").item()),
                    panel.tooltipAt(big.x, big.y));
            assertTrue(panel.tooltipAt(big.x, big.y).contains("23 &gt; error 20"));
            assertNull(panel.tooltipAt(5, 5));          // the title of a package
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

    public void testTheMapIsDescribedButNotFocusable() {
        english(() -> {
            final TreemapPanel described = newPanel(name -> true);
            assertEquals("Map of Cyclomatic Complexity", described.getAccessibleContext().getAccessibleName());
            assertEquals("3 elements: 1 beyond the error limit, 0 beyond the warning limit",
                    described.getAccessibleContext().getAccessibleDescription());
            assertFalse(described.isFocusable());
        });
    }

    public void testTheLegendHasOneLabelPerEntry() {
        final JComponent legend = english(() -> TreemapPanel.legend(MapTexts.legend(true, Set.of(MapFill.INSIDE))));
        final List<String> texts = new ArrayList<>();
        for (Component child : legend.getComponents()) {
            final JLabel label = (JLabel) child;
            assertNotNull(label.getIcon());
            texts.add(label.getText());
        }
        assertEquals(List.of("OK", "Warning", "Error"), texts);
    }
}
