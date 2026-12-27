package stau.metro.ui.charts;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.io.NioFiles;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.catalog.Direction;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;
import stau.metro.ui.AddedExtension;
import stau.metro.ui.ImageExport;
import stau.metro.ui.ImageFiles;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartElement;
import stau.metro.ui.results.MetricsView;

import javax.swing.JPanel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static stau.metro.thresholds.Severity.*;

public class ChartExportTest extends BasePlatformTestCase {

    private static final List<Limit> CC_LIMITS = List.of(
            new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10, Source.REFERENCE),
            new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE));

    private static ChartElement now(String name, double value, Severity zone) {
        return new ChartElement(name, value, null, zone, NONE);
    }

    private static ChartData complexity(boolean snapshot, List<ChartElement> elements) {
        return new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE, CC_LIMITS, snapshot,
                elements);
    }

    private static ChartData sample() {
        return complexity(false, List.of(now("p.A.a()", 4, OK), now("p.A.b()", 12, WARNING),
                now("q.B.c()", 23, ERROR), now("q.B.d()", 5, OK)));
    }

    private static boolean isPng(byte[] bytes) {
        return bytes.length > 8 && bytes[0] == (byte) 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G';
    }

    public void testTheFormatIsTheOneOfTheExtension() {
        assertEquals(ImageExport.Format.SVG, ImageExport.Format.of("report.svg"));
        assertEquals(ImageExport.Format.SVG, ImageExport.Format.of("REPORT.SVG"));
        assertEquals(ImageExport.Format.PNG, ImageExport.Format.of("report.png"));
        assertEquals(ImageExport.Format.PNG, ImageExport.Format.of("report"));
        assertEquals("report.png", ImageExport.Format.withExtension("report"));
        assertEquals("report.svg", ImageExport.Format.withExtension("report.svg"));
        assertEquals("report.Png", ImageExport.Format.withExtension("report.Png"));
        assertEquals("report.txt.png", ImageExport.Format.withExtension("report.txt"));
    }

    // The save panel of macOS adds the first extension of the filter, png, to a name that ends in another
    public void testTheExtensionTheMacOsPanelAddsIsNotTheFormat() {
        assertEquals("cc.svg", ImageExport.Format.withExtension("cc.svg.png"));
        assertEquals("/tmp/cc.svg", ImageExport.Format.withExtension("/tmp/cc.svg.png"));
        assertEquals("cc.SVG", ImageExport.Format.withExtension("cc.SVG.PNG"));
        assertEquals("cc.png", ImageExport.Format.withExtension("cc.png"));
        assertEquals("cc.png", ImageExport.Format.withExtension("cc"));
        assertEquals("cc.png", ImageExport.Format.withExtension("cc.png.png"));
        assertEquals("cc.txt.png", ImageExport.Format.withExtension("cc.txt.png"));
        assertEquals(ImageExport.Format.SVG, ImageExport.Format.of(ImageExport.Format.withExtension("cc.svg.png")));
        assertEquals(ImageExport.Format.PNG, ImageExport.Format.of(ImageExport.Format.withExtension("cc.png")));
    }

    public void testTheDefaultNameHasTheMetricAndTheTab() {
        assertEquals("v_G-distribution", ChartsDialog.defaultFileName(sample(), ChartKind.DISTRIBUTION));
    }

    public void testADistributionIsWrittenAsSvgAndPng() throws IOException {
        final ChartData data = sample();
        final DistributionTab tab = new DistributionTab(data);

        assertTrue(tab.exportable());
        final ImageExport export = tab.export();
        assertNotNull(export);
        final String svg = export.svg();
        assertTrue(svg, svg.contains("<svg"));
        assertTrue(isPng(export.png()));
    }

    public void testTheLogScaleIsInTheExportedChart() throws IOException {
        final ChartData data = sample();
        final String distribution = new DistributionTab(data).export(ValueScale.LOG).svg();
        final String cumulative = new CumulativeTab(data).export(ValueScale.LOG).svg();

        assertTrue(distribution, distribution.contains("log(1 + x)"));
        assertTrue(cumulative, cumulative.contains("log(1 + x)"));
        assertFalse(new DistributionTab(data).export().svg().contains("log(1 + x)"));
    }

    public void testACumulativeChartIsWrittenAsSvgAndPng() throws IOException {
        final CumulativeTab tab = new CumulativeTab(sample());

        final ImageExport export = tab.export();
        assertNotNull(export);
        assertTrue(export.svg().contains("<svg"));
        assertTrue(isPng(export.png()));
    }

    public void testTheFileFormatFollowsTheExtension() throws IOException {
        final ImageExport export = new DistributionTab(sample()).export();
        final Path dir = Files.createTempDirectory("stau-metro-export");
        try {
            final Path svg = dir.resolve("chart.svg");
            final Path png = dir.resolve("chart.png");
            export.write(svg);
            export.write(png);

            assertTrue(Files.readString(svg, StandardCharsets.UTF_8).contains("<svg"));
            assertTrue(isPng(Files.readAllBytes(png)));
        } finally {
            Files.deleteIfExists(dir.resolve("chart.svg"));
            Files.deleteIfExists(dir.resolve("chart.png"));
            Files.deleteIfExists(dir);
        }
    }

    public void testASpecLetsPlotRejectsIsAnIoError() {
        final Map<String, Object> spec = SpecSupport.plot(SpecSupport.list(SpecSupport.map("geom", "no_such_geom")),
                SpecSupport.list());

        assertThrows(IOException.class, () -> new PlotExport(spec).svg());
        assertThrows(IOException.class, () -> new PlotExport(spec).png());
    }

    public void testATabWithoutAChartHasNothingToExport() {
        final ChartData empty = complexity(false, List.of(new ChartElement("a", null, null, NONE, NONE)));
        final ChartData withoutThresholds = new ChartData(MethodMetrics.LINES_OF_CODE, Direction.HIGHER_IS_WORSE,
                List.of(), true, List.of(new ChartElement("a", 3.0, 1.0, NONE, NONE)));

        assertFalse(new DistributionTab(empty).exportable());
        assertNull(new DistributionTab(empty).export());
        assertFalse(new CumulativeTab(empty).exportable());
        assertNull(new CumulativeTab(empty).export());
        assertFalse(new ChangesTab(withoutThresholds, name -> true).exportable());
        assertNull(new ChangesTab(withoutThresholds, name -> true).export());
        assertFalse(new ConcentrationTab(sample(), name -> true).exportable());
        assertNull(new ConcentrationTab(sample(), name -> true).export());
    }

    public void testTheChangesChartOfAMetricWithThresholdsIsExported() throws IOException {
        final ChartData data = complexity(true, List.of(
                new ChartElement("a", 12.0, 4.0, WARNING, OK), new ChartElement("b", 3.0, 3.0, OK, OK)));
        final ChangesTab tab = new ChangesTab(data, name -> true);

        assertTrue(tab.exportable());
        assertTrue(tab.export().svg().contains("<svg"));
    }

    // MTR-130: on macOS the save panel returns cc.svg.png for cc.svg and asks only about replacing that name, so an
    // existing cc.svg is replaced only after asking
    public void testAnExistingFileOfTheCorrectedNameIsReplacedOnlyAfterAsking() throws IOException {
        final Path directory = Files.createTempDirectory("charts");
        try {
            final String chosen = directory.resolve("cc.svg.png").toString();
            final String corrected = ImageExport.Format.withExtension(chosen);
            assertEquals(directory.resolve("cc.svg").toString(), corrected);
            assertFalse(AddedExtension.replacesAnotherFile(chosen, corrected));

            Files.writeString(Path.of(corrected), "<svg/>");
            assertTrue(AddedExtension.replacesAnotherFile(chosen, corrected));

            // A name the dialog returned as it is was already asked about by the dialog
            final String png = directory.resolve("cc.png").toString();
            Files.writeString(Path.of(png), "png");
            assertFalse(AddedExtension.replacesAnotherFile(png, ImageExport.Format.withExtension(png)));
        } finally {
            NioFiles.deleteRecursively(directory);
        }
    }

    public void testTheWrittenChartIsInTheVfsRightAway() throws IOException {
        final Path directory = Files.createTempDirectory("charts-vfs");
        try {
            final VirtualFile parent = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory);
            assertNotNull(parent);
            assertEquals(0, parent.getChildren().length);
            final Path file = directory.resolve("cc.svg");

            ImageFiles.writeAndRefresh(new DistributionTab(sample()).export().prepare(ImageExport.Format.SVG), file);

            assertNotNull(LocalFileSystem.getInstance().findFileByNioFile(file));
        } finally {
            NioFiles.deleteRecursively(directory);
        }
    }

    // MTR-156: the chart is encoded and written by a background task, not by the dialog on the EDT, and the file is
    // then in the VFS, so that the Project view shows it
    public void testTheExportedChartIsInTheVfsAndNotWrittenOnTheCaller() throws Exception {
        final Path directory = Files.createTempDirectory("charts-vfs");
        try {
            final VirtualFile parent = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory);
            assertNotNull(parent);
            assertEquals(0, parent.getChildren().length);
            final Path file = directory.resolve("cc.svg");
            final List<Boolean> onEdt = new CopyOnWriteArrayList<>();
            final ImageExport export = new ImageExport() {
                @Override
                public String svg() {
                    onEdt.add(ApplicationManager.getApplication().isDispatchThread());
                    return "<svg/>";
                }

                @Override
                public byte[] png() {
                    return new byte[0];
                }
            };

            new ImageFiles(getProject(), MetricsView.TOOL_WINDOW_ID, new JPanel())
                    .writeInBackground(export.prepare(ImageExport.Format.SVG), "Export Chart", file);
            PlatformTestUtil.waitWithEventsDispatching("The chart was not written",
                    () -> LocalFileSystem.getInstance().findFileByNioFile(file) != null && !onEdt.isEmpty(), 20);

            assertNotNull(LocalFileSystem.getInstance().findFileByNioFile(file));
            assertEquals("<svg/>", Files.readString(file));
            assertEquals(List.of(false), onEdt.stream().distinct().toList());
        } finally {
            NioFiles.deleteRecursively(directory);
        }
    }
}
