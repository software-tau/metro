package stau.metro.ui.charts;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.io.NioFiles;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.scale.JBUIScale;
import com.intellij.util.ui.JBFont;
import stau.metro.catalog.Direction;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;
import stau.metro.ui.AddedExtension;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartElement;

import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.UIManager;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
        assertEquals(ChartExport.Format.SVG, ChartExport.Format.of("report.svg"));
        assertEquals(ChartExport.Format.SVG, ChartExport.Format.of("REPORT.SVG"));
        assertEquals(ChartExport.Format.PNG, ChartExport.Format.of("report.png"));
        assertEquals(ChartExport.Format.PNG, ChartExport.Format.of("report"));
        assertEquals("report.png", ChartExport.Format.withExtension("report"));
        assertEquals("report.svg", ChartExport.Format.withExtension("report.svg"));
        assertEquals("report.Png", ChartExport.Format.withExtension("report.Png"));
        assertEquals("report.txt.png", ChartExport.Format.withExtension("report.txt"));
    }

    // The save panel of macOS adds the first extension of the filter, png, to a name that ends in another
    public void testTheExtensionTheMacOsPanelAddsIsNotTheFormat() {
        assertEquals("cc.svg", ChartExport.Format.withExtension("cc.svg.png"));
        assertEquals("/tmp/cc.svg", ChartExport.Format.withExtension("/tmp/cc.svg.png"));
        assertEquals("cc.SVG", ChartExport.Format.withExtension("cc.SVG.PNG"));
        assertEquals("cc.png", ChartExport.Format.withExtension("cc.png"));
        assertEquals("cc.png", ChartExport.Format.withExtension("cc"));
        assertEquals("cc.png", ChartExport.Format.withExtension("cc.png.png"));
        assertEquals("cc.txt.png", ChartExport.Format.withExtension("cc.txt.png"));
        assertEquals(ChartExport.Format.SVG, ChartExport.Format.of(ChartExport.Format.withExtension("cc.svg.png")));
        assertEquals(ChartExport.Format.PNG, ChartExport.Format.of(ChartExport.Format.withExtension("cc.png")));
    }

    public void testTheDefaultNameHasTheMetricAndTheTab() {
        assertEquals("v_G-distribution", ChartsDialog.defaultFileName(sample(), ChartKind.DISTRIBUTION));
        assertEquals("v_G-map", ChartsDialog.defaultFileName(sample(), ChartKind.MAP));
    }

    public void testADistributionIsWrittenAsSvgAndPng() throws IOException {
        final ChartData data = sample();
        final DistributionTab tab = new DistributionTab(data);

        assertTrue(tab.exportable());
        final ChartExport export = tab.export();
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

        final ChartExport export = tab.export();
        assertNotNull(export);
        assertTrue(export.svg().contains("<svg"));
        assertTrue(isPng(export.png()));
    }

    public void testTheFileFormatFollowsTheExtension() throws IOException {
        final ChartExport export = new DistributionTab(sample()).export();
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

        assertThrows(IOException.class, () -> ChartExport.plot(spec).svg());
        assertThrows(IOException.class, () -> ChartExport.plot(spec).png());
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

    private static MapGroup map(ChartData data) {
        final Map<String, CodeSpan> spans = new HashMap<>();
        spans.put("p.A.a()", new CodeSpan("p", "/src/p/A.java", 0, 100, 12));
        spans.put("p.A.b()", new CodeSpan("p", "/src/p/A.java", 200, 300, 6));
        spans.put("q.B.c()", new CodeSpan("q", "/src/q/B.java", 0, 100, 9));
        spans.put("q.B.d()", new CodeSpan("q", "/src/q/B.java", 200, 300, 3));
        return MapGroup.of(MetricLevel.METHOD, data.hasThresholds(), data.elements(), spans);
    }

    public void testTheMapSvgHasARectangleAndATextPerItemAndTheLegend() throws IOException {
        final ChartData data = sample();
        final MapExport export = new MapExport(data, map(data));

        final String svg = export.svg();

        assertTrue(svg.startsWith("<svg"));
        assertTrue(svg, svg.contains("viewBox=\"0 0 1400 900\""));
        assertEquals(4, svg.split("<title>", -1).length - 1);
        assertTrue(svg, svg.contains(ChartTheme.hex(ChartTheme.color(MapFill.ERROR))));
        assertTrue(svg, svg.contains(">p<"));            // the title of a package
        assertTrue(svg, svg.contains(">A.java<"));      // and of a file
    }

    public void testTheMapSvgEscapesTheNames() throws IOException {
        final ChartElement element = now("p.<T>&A.m()", 3, NONE);
        final ChartData data = new ChartData(MethodMetrics.LINES_OF_CODE, Direction.HIGHER_IS_WORSE, List.of(), false,
                List.of(element));
        final Map<String, CodeSpan> spans = Map.of("p.<T>&A.m()", new CodeSpan("p", "/src/p/A.java", 0, 100, 12));
        final MapGroup group = MapGroup.of(MetricLevel.METHOD, false, data.elements(), spans);

        final String svg = new MapExport(data, group).svg();

        assertFalse(svg, svg.contains("<T>"));
        assertTrue(svg, svg.contains("&lt;T&gt;&amp;A.m()"));
    }

    public void testTheMapPngIsTheFullSizeImageOfTheMapAndItsLegend() throws IOException {
        final ChartData data = sample();
        final MapExport export = new MapExport(data, map(data));

        final BufferedImage image = ImageIO.read(new ByteArrayInputStream(export.png()));

        assertEquals(1400, image.getWidth());
        assertEquals(900, image.getHeight());
        final MapLayout.Cell cell = export.layout().cellOf("q.B.c()");
        final int x = (int) (cell.x() + cell.width() * 0.75);
        final int y = (int) (cell.y() + cell.height() * 0.75);
        assertEquals(ChartTheme.color(MapFill.ERROR).getRGB() & 0xFFFFFF, image.getRGB(x, y) & 0xFFFFFF);
    }

    public void testTheCaptionOfAZoomedMapIsWrittenAboveItAndEscaped() throws IOException {
        final ChartData data = sample();
        final MapGroup map = map(data);
        final MapExport plain = new MapExport(data, map);
        final MapExport captioned = new MapExport(data, map, "Whole map › p<q>");
        assertFalse(plain.svg().contains("Whole map"));
        assertTrue(captioned.svg().contains("Whole map › p&lt;q&gt;"));
        // the map is drawn lower and a little shorter to make room for the caption
        assertTrue(captioned.layout().root().height() < plain.layout().root().height());
        final BufferedImage image = ImageIO.read(new ByteArrayInputStream(captioned.png()));
        assertEquals(MapExport.WIDTH, image.getWidth());
        assertEquals(MapExport.HEIGHT, image.getHeight());
    }

    // At 200% the text is taller than the rows of the legend and the caption are at 100%
    public void testTheLegendAndTheCaptionAreNotCutWhenTheIdeIsZoomed() throws IOException {
        final ChartData data = sample();
        final Font font = UIManager.getFont("Label.font");
        final float scale = JBUIScale.scale(1f);
        final MapExport export = new MapExport(data, map(data), "Whole map › p");
        try {
            JBUIScale.setUserScaleFactorForTest(2f);
            UIManager.put("Label.font", font.deriveFont(font.getSize2D() * 2));
            final FontMetrics metrics = new JPanel().getFontMetrics(JBFont.label());

            final Matcher texts = Pattern.compile("(?s)<text x=\"\\d+\" y=\"(\\d+)\"").matcher(export.svg());
            final List<Integer> baselines = texts.results().map(text -> Integer.parseInt(text.group(1))).toList();
            assertTrue(baselines.get(0) >= metrics.getAscent());
            assertTrue(baselines.getLast() + metrics.getDescent() <= MapExport.HEIGHT);

            // text that is cut reaches the edge of the image
            final BufferedImage image = ImageIO.read(new ByteArrayInputStream(export.png()));
            for (int x = 0; x < image.getWidth(); x++) {
                assertEquals("top " + x, image.getRGB(image.getWidth() - 1, 0), image.getRGB(x, 0));
                assertEquals("bottom " + x, image.getRGB(image.getWidth() - 1, MapExport.HEIGHT - 1),
                        image.getRGB(x, MapExport.HEIGHT - 1));
            }
        } finally {
            UIManager.put("Label.font", font);
            JBUIScale.setUserScaleFactorForTest(scale);
        }
    }

    public void testAMapThatIsNotCountedHasNoExport() {
        final MapTab tab = new MapTab(sample(), name -> true, name -> null);

        assertFalse(tab.exportable());
        assertNull(tab.export());
    }

    // MTR-130: on macOS the save panel returns cc.svg.png for cc.svg and asks only about replacing that name, so an
    // existing cc.svg is replaced only after asking
    public void testAnExistingFileOfTheCorrectedNameIsReplacedOnlyAfterAsking() throws IOException {
        final Path directory = Files.createTempDirectory("charts");
        try {
            final String chosen = directory.resolve("cc.svg.png").toString();
            final String corrected = ChartExport.Format.withExtension(chosen);
            assertEquals(directory.resolve("cc.svg").toString(), corrected);
            assertFalse(AddedExtension.replacesAnotherFile(chosen, corrected));

            Files.writeString(Path.of(corrected), "<svg/>");
            assertTrue(AddedExtension.replacesAnotherFile(chosen, corrected));

            // A name the dialog returned as it is was already asked about by the dialog
            final String png = directory.resolve("cc.png").toString();
            Files.writeString(Path.of(png), "png");
            assertFalse(AddedExtension.replacesAnotherFile(png, ChartExport.Format.withExtension(png)));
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

            ChartsDialog.writeAndRefresh(new DistributionTab(sample()).export().prepare(ChartExport.Format.SVG), file);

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
            final ChartExport export = new ChartExport() {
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

            ChartsDialog.writeInBackground(getProject(), new JPanel(), export.prepare(ChartExport.Format.SVG), file);
            PlatformTestUtil.waitWithEventsDispatching("The chart was not written",
                    () -> LocalFileSystem.getInstance().findFileByNioFile(file) != null && !onEdt.isEmpty(), 20);

            assertNotNull(LocalFileSystem.getInstance().findFileByNioFile(file));
            assertEquals("<svg/>", Files.readString(file));
            assertEquals(List.of(false), onEdt.stream().distinct().toList());
        } finally {
            NioFiles.deleteRecursively(directory);
        }
    }

    // MTR-156: the Swing panel of the map is painted in the EDT, by prepare; what is left for the background is a
    // finished image, which a thread that is not the EDT can encode and write, with the same bytes as png()
    public void testTheMapPngIsPaintedInPrepareAndWrittenByAnotherThread() throws Exception {
        final ChartData data = sample();
        final MapExport export = new MapExport(data, map(data), "Whole map");
        final Path directory = Files.createTempDirectory("charts-map");
        try {
            final ChartExport.Ready ready = export.prepare(ChartExport.Format.PNG);
            final Path file = directory.resolve("map.png");

            ApplicationManager.getApplication().executeOnPooledThread(() -> {
                try {
                    ready.writeTo(file);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }).get(30, TimeUnit.SECONDS);

            assertTrue(Arrays.equals(export.png(), Files.readAllBytes(file)));
            // write() goes through prepare() too
            final Path written = directory.resolve("again.png");
            export.write(written);
            assertTrue(Arrays.equals(Files.readAllBytes(file), Files.readAllBytes(written)));
        } finally {
            NioFiles.deleteRecursively(directory);
        }
    }
}
