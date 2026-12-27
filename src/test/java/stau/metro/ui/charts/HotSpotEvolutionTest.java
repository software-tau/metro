package stau.metro.ui.charts;

import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.hotspots.HotSpotTrend;
import stau.metro.i18n.StauLocale;
import stau.metro.run.LeftOut;
import stau.metro.run.TimeStamp;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/// The chart of the hot spots of the last runs, which the line of the Summary opens.
public class HotSpotEvolutionTest extends BasePlatformTestCase {

    private static HotSpotTrend.Point point(int minute, boolean current, int total, int errors) {
        return new HotSpotTrend.Point(new TimeStamp(
                String.format("Fri, 4 Dec 2026 10:%02d:00 +01:00 [Europe/Madrid]", minute)), current, total, errors);
    }

    private final HotSpotEvolution evolution = new HotSpotEvolution(new HotSpotTrend(
            List.of(point(1, false, 375, 60), point(2, false, 370, 58), point(3, true, 363, 52)),
            Map.of(LeftOut.OTHER_VERSION, 2)));

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> maps(Map<String, Object> spec, String name) {
        return (List<Map<String, Object>>) spec.get(name);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> column(Map<String, Object> layer, String name) {
        return (List<Object>) ((Map<String, Object>) layer.get("data")).get(name);
    }

    private static Map<String, Object> scale(Map<String, Object> spec, String aesthetic) {
        return maps(spec, "scales").stream().filter(scale -> aesthetic.equals(scale.get("aesthetic"))).findFirst()
                .orElseThrow();
    }

    public void testTheFirstSeriesHasAllTheHotSpotsAndThoseOfEachSeverity() {
        final Map<String, Object> spec = StauLocale.withOverride(Locale.ENGLISH,
                () -> evolution.build(HotSpotEvolution.Series.ALL));

        // a line, its points and the ring of the run shown, for each of the three
        final List<Map<String, Object>> layers = maps(spec, "layers");
        assertEquals(9, layers.size());
        assertEquals(List.of(375.0, 370.0, 363.0), column(layers.get(0), "y"));
        assertEquals(List.of(315.0, 312.0, 311.0), column(layers.get(3), "y"));
        assertEquals(List.of(60.0, 58.0, 52.0), column(layers.get(6), "y"));
        assertEquals(List.of(363.0), column(layers.get(2), "y"));
        assertEquals("Fri, 4 Dec 2026 10:03:00 CET (these results): hot spots 363 · errors 52 · warnings 311",
                column(layers.get(1), "tip").get(2));
        assertEquals(List.of("All", "Warnings", "Errors"), scale(spec, "color").get("limits"));
        assertEquals("told apart by their shape too", 3,
                ((List<?>) scale(spec, "shape").get("values")).stream().distinct().count());
        assertEquals("from 0", List.of(0.0, 375.0), scale(spec, "y").get("limits"));
    }

    public void testTheErrorsAloneHaveTheirOwnAxisAndNoLegend() {
        final Map<String, Object> spec = StauLocale.withOverride(Locale.ENGLISH,
                () -> evolution.build(HotSpotEvolution.Series.ERRORS));

        assertEquals(3, maps(spec, "layers").size());
        assertEquals("Errors", scale(spec, "y").get("name"));
        // 52 to 60 do not go from the bottom to the top: the axis covers a quarter of 60
        assertEquals(List.of(48.5, 63.5), scale(spec, "y").get("limits"));
        assertEquals("none", scale(spec, "color").get("guide"));
    }

    public void testTheSentencesSayWhatTheRunShownHasAndTheRunsLeftOut() {
        assertEquals(List.of("These results (the points with a ring): hot spots 363 · errors 52 · warnings 311",
                        "Hot spots of the last 3 runs of this scope and profile: between 363 and 375.",
                        "All the runs use the current thresholds and accepted values.",
                        "Runs left out: another version of the plugin (2)"),
                StauLocale.withOverride(Locale.ENGLISH, () -> evolution.summary(HotSpotEvolution.Series.ALL)));
    }

    public void testTheDialogOpensWithTheHotSpotsAndExportsTheirChart() throws IOException {
        final EvolutionDialog<HotSpotEvolution.Series> dialog = StauLocale.withOverride(Locale.ENGLISH,
                () -> new EvolutionDialog<>(getProject(), evolution));
        final File file = FileUtil.createTempFile("evolution", ".svg", true);
        try {
            assertEquals("Evolution: Hot Spots", dialog.getTitle());
            assertEquals(HotSpotEvolution.Series.ALL, dialog.selectedSeries());
            assertEquals(1, dialog.chartHolder().getComponentCount());
            dialog.export().write(file.toPath());
            assertTrue(FileUtil.loadFile(file).contains("<svg"));
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }
}
