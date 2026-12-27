package stau.metro.ui.results;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.components.JBLabel;
import stau.metro.hotspots.HotSpotTrend;
import stau.metro.run.LeftOut;
import stau.metro.run.TimeStamp;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static stau.metro.testutil.Languages.english;

/// The line of the last runs beside the count of hot spots of the Summary.
public class HotSpotTrendLineTest extends BasePlatformTestCase {

    private final HotSpotTrendLine line = new HotSpotTrendLine();

    private static HotSpotTrend trend(int... totals) {
        final List<HotSpotTrend.Point> points = new ArrayList<>();
        for (int i = 0; i < totals.length; i++) {
            points.add(new HotSpotTrend.Point(
                    new TimeStamp(String.format("Fri, 4 Dec 2026 10:%02d:00 +01:00 [Europe/Madrid]", i)),
                    i == totals.length - 1, totals[i], 0));
        }
        return new HotSpotTrend(points, Map.of());
    }

    private void show(HotSpotTrend trend, List<HotSpotTrend> opened) {
        english(() -> line.show(trend, opened == null ? null : opened::add));
    }

    public void testItIsThereOnlyWithTwoRunsOrMore() {
        assertFalse(line.component().isVisible());
        show(trend(5), null);
        assertFalse(line.component().isVisible());
        assertNull(line.shown());
        final HotSpotTrend two = trend(5, 3);
        show(two, null);
        assertTrue(line.component().isVisible());
        assertSame(two, line.shown());
        show(null, null);
        assertFalse(line.component().isVisible());
    }

    public void testAClickOpensTheChart() {
        final List<HotSpotTrend> opened = new ArrayList<>();
        final HotSpotTrend trend = trend(9, 5, 3);
        show(trend, opened);

        assertSame(line.component(), line.link().getParent());
        assertEquals("2 fewer than at 10:01", line.link().getText());
        assertEquals("Hot spots: 2 fewer than at 10:01", line.link().getAccessibleContext().getAccessibleName());
        final String tooltip = line.link().getToolTipText();
        assertTrue(tooltip, tooltip.contains("between 3 and 9") && tooltip.contains("Click to see their evolution"));
        line.link().doClick();
        assertEquals(List.of(trend), opened);
    }

    // The line says the same without the charts module of the IDE, but there is nothing to open
    public void testWithoutChartsItIsAText() {
        show(trend(5, 3), null);

        assertNull(line.link().getParent());
        assertSame(line.component(), line.label().getParent());
        assertEquals("2 fewer than at 10:00", line.label().getText());
        assertNotNull(line.label().getIcon());
        assertEquals("Hot spots: 2 fewer than at 10:00", line.label().getAccessibleContext().getAccessibleName());
        assertFalse(line.label().getToolTipText().contains("Click"));
    }

    // The words say more than a line without an axis: they stay, and the drawing goes
    public void testInANarrowRowTheWordsStayWithoutTheDrawing() {
        final WrappingRow row = new WrappingRow();
        row.add(new JBLabel("Hot spots: 3 of 10 elements"));
        line.addTo(row, row, row::countRows);
        row.add(new JBLabel("All"));
        row.add(new JBLabel("methods 3"));
        final JBLabel hidden = new JBLabel("a level without hot spots, whose link is not shown");
        hidden.setVisible(false);
        row.add(hidden);
        final HotSpotTrend trend = trend(5, 3);
        show(trend, new ArrayList<>());
        int whole = 1;
        for (row.setSize(whole, 20); row.countRows() > 1; row.setSize(whole, 20)) {
            whole++;
        }
        assertNotNull(line.link().getIcon());

        row.setSize(whole - 1, 20);
        show(trend, new ArrayList<>());
        assertNull(line.link().getIcon());
        assertEquals("2 fewer than at 10:00", line.link().getText());
        assertEquals("without it, all is in the row", 1, row.countRows());
        assertEquals("Hot spots: 2 fewer than at 10:00", line.link().getAccessibleContext().getAccessibleName());

        row.setSize(whole, 20);
        show(trend, new ArrayList<>());
        assertEquals("2 fewer than at 10:00", line.link().getText());
        assertNotNull(line.link().getIcon());
    }

    // After an update of the plugin the difference would go away and nothing would say why
    public void testWhenNoEarlierRunIsComparableItSaysSo() {
        final HotSpotTrend alone = new HotSpotTrend(trend(5).points(), Map.of(LeftOut.OTHER_VERSION, 3));
        final List<HotSpotTrend> opened = new ArrayList<>();
        show(alone, opened);

        assertTrue(line.component().isVisible());
        assertNull("nothing to open", line.link().getParent());
        assertEquals("Earlier runs are not comparable", line.label().getText());
        assertNull(line.label().getIcon());
        final String tooltip = line.label().getToolTipText();
        assertTrue(tooltip, tooltip.contains("another version of the plugin (3)"));

        // later runs are no reason
        show(new HotSpotTrend(trend(5).points(), Map.of(LeftOut.LATER, 3)), opened);
        assertFalse(line.component().isVisible());
    }
}
