package stau.metro.ui.map;

import com.intellij.openapi.util.text.StringUtil;
import com.intellij.util.ui.GraphicsUtil;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.ui.ImageExport;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;

import static stau.metro.ui.ChartColors.hex;

/// The map as an image of a report: the group it shows now below what it is, with its legend, 1400 × 900 points. The
/// SVG is written here, from the layout; the PNG is the Swing panel painted off screen, so that it is what the tab
/// draws. The text has the size it has in the IDE, zoomed or not, and what holds it grows with it; the image does not.
///
/// @param path the groups from the whole map to the one shown, which is drawn
record MapExport(@NotNull MapColoring coloring, @NotNull List<MapGroup> path) implements ImageExport {

    static final int WIDTH = 1400;
    static final int HEIGHT = 900;
    // The height of the legend, and of the caption, unless their text needs more
    private static final int ROW_HEIGHT = 28;
    // Sizes to scale with the zoom of the IDE, as those of the panel (TreemapPanel) and the legend (LegendPanel)
    private static final int ROW_PADDING = 8;
    private static final int GAP = 12;
    private static final int SWATCH = 12;
    private static final int SWATCH_GAP = 5;
    private static final int TITLE_PADDING = 4;
    private static final int GAP_FROM = 3;

    MapExport {
        path = List.copyOf(path);
    }

    private @NotNull MapGroup view() {
        return path.getLast();
    }

    /// @return what the map is colored by and, when it is zoomed, where
    @NotNull @Nls String caption() {
        return path.size() == 1 ? coloring.title() : coloring.title() + " · " + MapTexts.breadcrumb(path);
    }

    private static int rowHeight(FontMetrics metrics) {
        return Math.max(ROW_HEIGHT, metrics.getHeight() + JBUI.scale(ROW_PADDING));
    }

    private static int mapHeight(FontMetrics metrics) {
        return HEIGHT - 2 * rowHeight(metrics);
    }

    /// @return the layout of the map in the image, between the caption and the legend
    @NotNull MapLayout layout() {
        final FontMetrics metrics = metricsOf(JBFont.label());
        return MapLayout.of(view(), WIDTH, mapHeight(metrics), titleHeight(metrics));
    }

    private static int titleHeight(FontMetrics metrics) {
        return metrics.getHeight() + JBUI.scale(TITLE_PADDING);
    }

    private static int baselineIn(int height, FontMetrics metrics) {
        return (height - metrics.getHeight()) / 2 + metrics.getAscent();
    }

    @Override
    public @NotNull String svg() {
        final Font font = JBFont.label();
        final FontMetrics metrics = metricsOf(font);
        final int titleHeight = titleHeight(metrics);
        final MapLayout layout = MapLayout.of(view(), WIDTH, mapHeight(metrics), titleHeight);
        final StringBuilder svg = new StringBuilder(16 * 1024);
        svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"").append(WIDTH).append("\" height=\"")
                .append(HEIGHT).append("\" viewBox=\"0 0 ").append(WIDTH).append(' ').append(HEIGHT)
                .append("\" font-family=\"").append(StringUtil.escapeXmlEntities(font.getFamily()))
                .append("\" font-size=\"").append(font.getSize()).append("\">\n");
        svg.append("<rect width=\"").append(WIDTH).append("\" height=\"").append(HEIGHT).append("\" fill=\"")
                .append(hex(UIUtil.getPanelBackground())).append("\"/>\n");
        text(svg, JBUI.scale(GAP), baselineIn(rowHeight(metrics), metrics), UIUtil.getLabelForeground(), caption());
        svg.append("<g transform=\"translate(0 ").append(rowHeight(metrics)).append(")\">\n");
        box(svg, layout.root(), metrics, metricsOf(TreemapPanel.labelFont()), titleHeight);
        svg.append("</g>\n");
        legend(svg, metrics);
        return svg.append("</svg>\n").toString();
    }

    private static void text(StringBuilder svg, long x, long baseline, Color color, String text) {
        svg.append("<text x=\"").append(x).append("\" y=\"").append(baseline).append("\" fill=\"").append(hex(color))
                .append("\">").append(StringUtil.escapeXmlEntities(text)).append("</text>\n");
    }

    private void box(StringBuilder svg, MapLayout.Box box, FontMetrics metrics, FontMetrics labels, int titleHeight) {
        if (box.titled()) {
            svg.append("<svg x=\"").append(number(box.x())).append("\" y=\"").append(number(box.y()))
                    .append("\" width=\"").append(number(box.width())).append("\" height=\"").append(titleHeight)
                    .append("\">");
            text(svg, JBUI.scale(TreemapPanel.MARGIN), baselineIn(titleHeight, metrics), UIUtil.getLabelForeground(),
                    TreemapPanel.titleOf(coloring, box.group(),
                            (int) box.width() - 2 * JBUI.scale(TreemapPanel.MARGIN), metrics));
            svg.append("</svg>\n");
        }
        for (MapLayout.Box child : box.boxes()) {
            box(svg, child, metrics, labels, titleHeight);
        }
        for (MapLayout.Cell cell : box.cells()) {
            cell(svg, cell, labels);
        }
    }

    private void cell(StringBuilder svg, MapLayout.Cell cell, FontMetrics labels) {
        if (cell.width() < 1 || cell.height() < 1) {
            return;
        }
        final long x = Math.round(cell.x());
        final long y = Math.round(cell.y());
        long width = Math.round(cell.x() + cell.width()) - x;
        long height = Math.round(cell.y() + cell.height()) - y;
        if (width >= GAP_FROM) {
            width--;
        }
        if (height >= GAP_FROM) {
            height--;
        }
        final MapFill fill = coloring.fillOf(cell.item().element());
        final String tooltip = String.join(" · ", MapTexts.tooltipLines(coloring, cell.item()));
        rectangle(svg, x, y, width, height, fill, tooltip);
        final List<String> label = TreemapPanel.labelOf(coloring, cell.item(), (int) width, (int) height, labels);
        if (!label.isEmpty()) {
            svg.append("<g font-size=\"").append(labels.getFont().getSize()).append("\">");
            final int margin = JBUI.scale(TreemapPanel.MARGIN);
            long baseline = y + margin + labels.getAscent();
            for (String line : label) {
                text(svg, x + margin, baseline, MapPalette.textOn(MapPalette.color(fill)), line);
                baseline += labels.getHeight();
            }
            svg.append("</g>\n");
        }
    }

    // A rectangle of the color of a fill, with the outline or the mark it has in the map
    private static void rectangle(StringBuilder svg, long x, long y, long width, long height, MapFill fill,
                                  String tooltip) {
        final Color color = MapPalette.color(fill);
        final Color outline = MapPalette.outline(fill);
        svg.append("<rect x=\"").append(x).append("\" y=\"").append(y).append("\" width=\"").append(width)
                .append("\" height=\"").append(height).append("\" fill=\"").append(hex(color)).append('"');
        if (outline != null) {
            svg.append(" stroke=\"").append(hex(outline)).append('"');
        }
        svg.append(tooltip.isEmpty() ? "/>\n"
                : "><title>" + StringUtil.escapeXmlEntities(tooltip) + "</title></rect>\n");
        final Polygon mark = MapMark.of(fill, (int) x, (int) y, (int) width, (int) height);
        if (mark != null) {
            svg.append("<path d=\"");
            for (int i = 0; i < mark.npoints; i++) {
                svg.append(i == 0 ? 'M' : 'L').append(mark.xpoints[i]).append(' ').append(mark.ypoints[i]);
            }
            svg.append("z\" fill=\"").append(hex(MapPalette.textOn(color))).append("\"/>\n");
        }
    }

    // The same entries as the legend of the tab, from the left
    private void legend(StringBuilder svg, FontMetrics metrics) {
        final int height = rowHeight(metrics);
        final int baseline = HEIGHT - height + baselineIn(height, metrics);
        final int swatch = JBUI.scale(SWATCH);
        final int gap = JBUI.scale(SWATCH_GAP);
        final int top = HEIGHT - height + (height - swatch) / 2;
        int x = JBUI.scale(GAP);
        final MapLegend.Scale scale = coloring.legend().scale();
        if (scale != null) {
            text(svg, x, baseline, UIUtil.getLabelForeground(), scale.low());
            x += metrics.stringWidth(scale.low()) + gap;
            for (MapLegend.Entry step : scale.steps()) {
                rectangle(svg, x, top, swatch, swatch, step.fill(), "");
                x += swatch + 1;
            }
            text(svg, x + gap, baseline, UIUtil.getLabelForeground(), scale.high());
            x += gap + metrics.stringWidth(scale.high()) + JBUI.scale(GAP);
        }
        for (MapLegend.Entry entry : coloring.legend().entries()) {
            rectangle(svg, x, top, swatch, swatch, entry.fill(), "");
            text(svg, x + swatch + gap, baseline, UIUtil.getLabelForeground(), entry.text());
            x += swatch + gap + metrics.stringWidth(entry.text()) + JBUI.scale(GAP);
        }
    }

    @Override
    public byte @NotNull [] png() throws IOException {
        return encode(image());
    }

    // The PNG is the Swing panel of the tab painted: the panel is created and painted in the EDT, and only the
    // encoding and the writing of the image are left to the background
    @Override
    public @NotNull Ready prepare(@NotNull Format format) throws IOException {
        if (format == Format.SVG) {
            return ImageExport.super.prepare(format);
        }
        final BufferedImage image = image();
        return file -> Files.write(file, encode(image));
    }

    // Creates and paints Swing components: call it in the EDT
    private @NotNull BufferedImage image() {
        final Font font = JBFont.label();
        final FontMetrics metrics = metricsOf(font);
        final int row = rowHeight(metrics);
        final int mapHeight = mapHeight(metrics);
        final TreemapPanel map = new TreemapPanel(coloring, new MapNavigation(view()),
                new TreemapPanel.Actions(element -> true, element -> true, element -> null));
        map.setFont(font);
        map.setSize(WIDTH, mapHeight);
        final LegendPanel legend = new LegendPanel(coloring.legend());
        final Dimension legendSize = legend.getPreferredSize();
        layOut(legend, legendSize);
        final BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        final Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(UIUtil.getPanelBackground());
            graphics.fillRect(0, 0, WIDTH, HEIGHT);
            graphics.setFont(font);
            graphics.setColor(UIUtil.getLabelForeground());
            GraphicsUtil.setupAntialiasing(graphics);
            graphics.drawString(caption(), JBUI.scale(GAP), baselineIn(row, metrics));
            paint(map, graphics, 0, row);
            paint(legend, graphics, JBUI.scale(GAP), HEIGHT - row + (row - legendSize.height) / 2);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static void layOut(Container container, Dimension size) {
        container.setSize(size);
        container.doLayout();
        container.validate();
    }

    private static void paint(Component component, Graphics2D graphics, int x, int y) {
        final Graphics2D part = (Graphics2D) graphics.create(x, y, component.getWidth(), component.getHeight());
        try {
            component.paint(part);
        } finally {
            part.dispose();
        }
    }

    private static byte @NotNull [] encode(@NotNull BufferedImage image) throws IOException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", bytes)) {
            throw new IOException("No PNG writer");
        }
        return bytes.toByteArray();
    }

    private static FontMetrics metricsOf(Font font) {
        final BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        final Graphics2D graphics = image.createGraphics();
        try {
            return graphics.getFontMetrics(font);
        } finally {
            graphics.dispose();
        }
    }

    private static String number(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
