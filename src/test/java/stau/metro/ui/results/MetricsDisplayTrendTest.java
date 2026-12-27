package stau.metro.ui.results;

import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.ExtensionTestUtil;
import stau.metro.hotspots.HotSpotTrend;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.RunHistory;
import stau.metro.run.TimeStamp;
import stau.metro.settings.MetricDisplaySpecification;

import java.io.IOException;
import java.util.List;

import static stau.metro.testutil.Languages.english;

/// The hot spots of the last runs of the history beside the count of the Summary.
public class MetricsDisplayTrendTest extends MetricsDisplayTestCase {

    @Override
    protected void tearDown() throws Exception {
        try {
            FileUtil.delete(RunHistory.getInstance(getProject()).getDirectory());
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    private static MetricsRun runOf(int minute, double... complexities) {
        final MetricsRun run = cyclomaticRun(complexities[0], complexities[1], complexities[2]);
        run.setTimestamp(new TimeStamp(String.format("Fri, 4 Dec 2026 10:%02d:00 +01:00 [Europe/Madrid]", minute)));
        run.setProfileName(selectedProfile().getName());
        run.setProfileKey(MetricsRun.profileKeyOf(selectedProfile()));
        run.setScopeKey("project");
        return run;
    }

    private HotSpotTrendLine shown(MetricsDisplay display, MetricsRun run, MetricsProfile profile) {
        english(() -> {
            display.setMetricsResults(new MetricDisplaySpecification(), run, profile);
            ResultsUpdates.waitForShown();
        });
        return display.getSummaryPanel().trendLine();
    }

    public void testTheSummaryShowsHowTheHotSpotsGo() throws IOException {
        RunHistory.getInstance(getProject()).save(runOf(1, 23, 12, 14));
        final MetricsDisplay display = new MetricsDisplay(getProject());

        final HotSpotTrendLine line = shown(display, runOf(2, 23, 12, 4), selectedProfile());

        final HotSpotTrend trend = line.shown();
        assertNotNull(trend);
        assertEquals(List.of(3, 2), trend.points().stream().map(HotSpotTrend.Point::total).toList());
        assertEquals(display.getSummaryPanel().hotSpotTable().getRowCount(), trend.current().total());
        assertEquals("1 fewer than at 10:01", line.link().getText());
    }

    public void testTheFirstRunHasNoLine() {
        assertNull(shown(new MetricsDisplay(getProject()), runOf(1, 23, 12, 4), selectedProfile()).shown());
    }

    // The plugin in an IDE without the charts module
    public void testWithoutChartsTheLineIsThereAndOpensNothing() throws IOException {
        ExtensionTestUtil.maskExtensions(ChartsProvider.EP_NAME, List.of(), getTestRootDisposable());
        RunHistory.getInstance(getProject()).save(runOf(1, 23, 12, 14));

        final HotSpotTrendLine line =
                shown(new MetricsDisplay(getProject()), runOf(2, 23, 12, 4), selectedProfile());

        assertNotNull(line.shown());
        assertNull(line.link().getParent());
        assertEquals("1 fewer than at 10:01", line.label().getText());
    }
}
