package stau.metro.ui.map;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.io.NioFiles;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.scale.JBUIScale;
import com.intellij.util.ui.JBFont;
import stau.metro.ui.ChartColors;
import stau.metro.ui.ImageExport;

import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.UIManager;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static stau.metro.testutil.Languages.english;

public class MapExportTest extends BasePlatformTestCase {

    private static MapExport whole() {
        return new MapExport(SampleMap.zones(), List.of(SampleMap.tree()));
    }

    private static MapExport zoomed() {
        final MapGroup root = SampleMap.tree();
        return new MapExport(SampleMap.zones(), List.of(root, root.groups().get(0)));
    }

    public void testTheSvgHasARectangleAndATextPerElementAndTheLegend() {
        final String svg = english(() -> whole().svg());
        assertTrue(svg.startsWith("<svg"));
        assertTrue(svg, svg.contains("viewBox=\"0 0 1400 900\""));
        assertEquals(3, svg.split("<title>", -1).length - 1);
        assertTrue(svg, svg.contains(ChartColors.hex(MapPalette.color(MapFill.ERROR))));
        assertTrue(svg, svg.contains(">p<"));                 // the title of a package
        assertTrue(svg, svg.contains(">A.java<"));            // and of a file
        assertTrue(svg, svg.contains(">A.big()<"));           // the name of an element
        assertTrue(svg, svg.contains(">23<"));                // and its value
        assertTrue(svg, svg.contains("Error &gt; 20"));       // the legend
        // the marks of what is beyond a threshold: that of the element and the two of the legend
        assertEquals(3, svg.split("<path", -1).length - 1);
    }

    public void testTheSvgOfAScaleHasItsEnds() {
        final String svg = english(() -> new MapExport(SampleMap.scale(), List.of(SampleMap.tree())).svg());
        assertTrue(svg, svg.contains(">4<"));
        assertTrue(svg, svg.contains(">23<"));
        assertTrue(svg, svg.contains(ChartColors.hex(MapPalette.color(MapFill.STEP_5))));
        assertFalse(svg, svg.contains("<path"));
    }

    public void testTheSvgEscapesTheNames() {
        final MapElement element = SampleMap.method("p.<T>&A.m()");
        final MapGroup group = MapGroup.of(List.of(element),
                Map.of(element, new CodeSpan("p", "/src/p/A.java", 0, 100, 12)), true);
        final String svg = english(() -> new MapExport(SampleMap.zones(), List.of(group)).svg());
        assertFalse(svg, svg.contains("<T>"));
        assertTrue(svg, svg.contains("&lt;T&gt;&amp;A.m()"));
    }

    // An image that is sent to somebody says what it is of
    public void testTheCaptionSaysWhatColorsTheMapAndWhereItIsZoomed() {
        assertEquals("Cyclomatic complexity", english(() -> whole().caption()));
        assertEquals("Cyclomatic complexity · Whole map › p", english(() -> zoomed().caption()));
        assertTrue(english(() -> zoomed().svg()).contains("Cyclomatic complexity · Whole map › p"));
    }

    public void testThePngIsTheFullSizeImageOfTheMap() throws IOException {
        final MapExport export = whole();
        final BufferedImage image = ImageIO.read(new ByteArrayInputStream(export.png()));
        assertEquals(1400, image.getWidth());
        assertEquals(900, image.getHeight());
        final MapLayout.Cell cell = export.layout().cellOf(SampleMap.BIG);
        assertNotNull(cell);
        final int top = (image.getHeight() - (int) export.layout().root().height()) / 2;      // the caption
        final int x = (int) (cell.x() + cell.width() * 0.75);
        final int y = top + (int) (cell.y() + cell.height() * 0.75);
        assertEquals(MapPalette.color(MapFill.ERROR).getRGB() & 0xFFFFFF, image.getRGB(x, y) & 0xFFFFFF);
    }

    // At 200% the text is taller than the rows of the legend and the caption are at 100%
    public void testTheLegendAndTheCaptionAreNotCutWhenTheIdeIsZoomed() throws IOException {
        final Font font = UIManager.getFont("Label.font");
        final float scale = JBUIScale.scale(1f);
        final MapExport export = zoomed();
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

    // MTR-156: the Swing panel of the map is painted in the EDT, by prepare; what is left for the background is a
    // finished image, which a thread that is not the EDT can encode and write, with the same bytes as png()
    public void testThePngIsPaintedInPrepareAndWrittenByAnotherThread() throws Exception {
        final MapExport export = whole();
        final Path directory = Files.createTempDirectory("metro-map");
        try {
            final ImageExport.Ready ready = export.prepare(ImageExport.Format.PNG);
            final Path file = directory.resolve("map.png");

            ApplicationManager.getApplication().executeOnPooledThread(() -> {
                try {
                    ready.writeTo(file);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }).get(30, TimeUnit.SECONDS);

            assertTrue(Arrays.equals(export.png(), Files.readAllBytes(file)));
        } finally {
            NioFiles.deleteRecursively(directory);
        }
    }
}
