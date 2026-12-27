package stau.metro.ui.charts;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static stau.metro.ui.charts.SpecSupport.list;
import static stau.metro.ui.charts.SpecSupport.map;
import static stau.metro.ui.charts.SpecSupport.plot;

public class DescribedChartTest extends BasePlatformTestCase {

    private static Map<String, Object> spec(List<Object> tips) {
        return plot(list(map("geom", "line", "data", map("x", list(1.0))),
                map("geom", "point", "data", map("tip", tips)),
                map("geom", "text", "label", "Error > 47")), list());
    }

    public void testTheDescriptionHasTheThresholdsAndWhatEachTooltipSaysOnce() {
        assertEquals("Error > 47. run 1: 3. run 2: 5",
                DescribedChart.describe(spec(list("run 1: 3", "run 2: 5", "run 1: 3"))));
        final Map<String, Object> plotData = spec(list());
        plotData.put("data", map("tip", list("Error · Now: 1")));
        assertEquals("Error > 47. Error · Now: 1", DescribedChart.describe(plotData));
    }

    public void testNobodyListensToHundredsOfPoints() {
        final List<Object> tips = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            tips.add("point " + i);
        }
        assertEquals("Error > 47", DescribedChart.describe(spec(tips)));
    }

    public void testAChartThatCannotBeDrawnIsItsReason() {
        final JLabel reason = new JLabel("no");
        assertSame(reason, DescribedChart.of("Distribution", spec(list()), drawn -> reason));
        final JComponent chart = DescribedChart.of("Distribution", spec(list()), drawn -> new JPanel());
        assertEquals("Distribution", chart.getAccessibleContext().getAccessibleName());
        assertEquals("Error > 47", chart.getAccessibleContext().getAccessibleDescription());
    }
}
