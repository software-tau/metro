package stau.metro.ui.charts;

import com.intellij.openapi.util.text.StringUtil;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.ui.results.ChartData;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/// The map as an image of a report: the group it shows now, with its legend, 1400 × 900 points. The SVG is written
/// here, from the layout; the PNG is the Swing panel painted off screen, so that it is what the tab draws. The text has
/// the size it has in the IDE, zoomed or not, and what holds it grows with it; the image does not.
///
/// @param view    the group the map shows: the whole map, or the group it is zoomed in
/// @param caption where the map is zoomed in, written above it; null for the whole map
record MapExport(@NotNull ChartData data, @NotNull MapGroup view, @Nullable String caption) implements ChartExport {

    static final int WIDTH = 1400;
    static final int HEIGHT = 900;
    // The height of the legend, and of the caption, unless their text needs more
    private static final int ROW_HEIGHT = 28;
    // Sizes to scale with the zoom of the IDE, as those of the panel (TreemapPanel)
    private static final int ROW_PADDING = 8;
    private static final int GAP = 8;
    private static final int SWATCH = 10;
    private static final int SWATCH_GAP = 4;
    private static final int TITLE_PADDING = 4;
    private static final int MARGIN = 3;
    private static final int MIN_LABEL_WIDTH = 40;
    private static final int GAP_FROM = 3;

    MapExport(@NotNull ChartData data, @NotNull MapGroup view) {
        this(data, view, null);
    }

    private static int rowHeight(FontMetrics metrics) {
        return Math.max(ROW_HEIGHT, metrics.getHeight() + JBUI.scale(ROW_PADDING));
    }

    private int captionHeight(FontMetrics metrics) {
        return caption == null ? 0 : rowHeight(metrics);
    }

    private int mapHeight(FontMetrics metrics) {
        return HEIGHT - rowHeight(metrics) - captionHeight(metrics);
    }

    private @NotNull Set<MapFill> used() {
        return view.allItems().stream().map(MapItem::fill).collect(Collectors.toSet());
    }

    /// @return the layout of the map in the image, between the caption and the legend
    @NotNull MapLayout layout() {
        final FontMetrics metrics = metricsOf(JBFont.label());
        return MapLayout.of(view, WIDTH, mapHeight(metrics), titleHeight(metrics));
    }

    private static int titleHeight(FontMetrics metrics) {
        return metrics.getHeight() + JBUI.scale(TITLE_PADDING);
    }

    @Override
    public @NotNull String svg() {
        final Font font = JBFont.label();
        final FontMetrics metrics = metricsOf(font);
        final int titleHeight = titleHeight(metrics);
        final MapLayout layout = MapLayout.of(view, WIDTH, mapHeight(metrics), titleHeight);
        final StringBuilder svg = new StringBuilder(16 * 1024);
        svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"").append(WIDTH).append("\" height=\"")
                .append(HEIGHT).append("\" viewBox=\"0 0 ").append(WIDTH).append(' ').append(HEIGHT)
                .append("\" font-family=\"").append(StringUtil.escapeXmlEntities(font.getFamily()))
                .append("\" font-size=\"").append(font.getSize()).append("\">\n");
        svg.append("<rect width=\"").append(WIDTH).append("\" height=\"").append(HEIGHT).append("\" fill=\"")
                .append(ChartTheme.hex(UIUtil.getPanelBackground())).append("\"/>\n");
        if (caption != null) {
            svg.append("<text x=\"").append(JBUI.scale(GAP)).append("\" y=\"")
                    .append((rowHeight(metrics) - metrics.getHeight()) / 2 + metrics.getAscent()).append("\" fill=\"")
                    .append(ChartTheme.hex(UIUtil.getLabelForeground())).append("\">")
                    .append(StringUtil.escapeXmlEntities(caption)).append("</text>\n");
        }
        svg.append("<g transform=\"translate(0 ").append(captionHeight(metrics)).append(")\">\n");
        box(svg, layout.root(), metrics, titleHeight);
        svg.append("</g>\n");
        legend(svg, metrics);
        return svg.append("</svg>\n").toString();
    }

    private void box(StringBuilder svg, MapLayout.Box box, FontMetrics metrics, int titleHeight) {
        if (box.titled()) {
            svg.append("<svg x=\"").append(number(box.x())).append("\" y=\"").append(number(box.y()))
                    .append("\" width=\"").append(number(box.width())).append("\" height=\"").append(titleHeight)
                    .append("\"><text x=\"").append(JBUI.scale(MARGIN)).append("\" y=\"")
                    .append((titleHeight - metrics.getHeight()) / 2 + metrics.getAscent()).append("\" fill=\"")
                    .append(ChartTheme.hex(UIUtil.getLabelForeground())).append("\">")
                    .append(StringUtil.escapeXmlEntities(MapTexts.groupTitle(box.group()))).append("</text></svg>\n");
        }
        for (MapLayout.Box child : box.boxes()) {
            box(svg, child, metrics, titleHeight);
        }
        for (MapLayout.Cell cell : box.cells()) {
            cell(svg, cell, metrics);
        }
    }

    private void cell(StringBuilder svg, MapLayout.Cell cell, FontMetrics metrics) {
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
        final Color fill = ChartTheme.color(cell.item().fill());
        svg.append("<rect x=\"").append(x).append("\" y=\"").append(y).append("\" width=\"").append(width)
                .append("\" height=\"").append(height).append("\" fill=\"").append(ChartTheme.hex(fill))
                .append("\"><title>")
                .append(StringUtil.escapeXmlEntities(String.join(" · ", MapTexts.tooltipLines(data, cell.item()))))
                .append("</title></rect>\n");
        final String name = cell.item().shortName();
        final int margin = JBUI.scale(MARGIN);
        if (width >= JBUI.scale(MIN_LABEL_WIDTH) && metrics.getHeight() + 2 * margin <= height
                && metrics.stringWidth(name) + 2 * margin <= width) {
            svg.append("<text x=\"").append(x + margin).append("\" y=\"")
                    .append(y + margin + metrics.getAscent()).append("\" fill=\"")
                    .append(ChartTheme.hex(ChartTheme.textOn(fill))).append("\">")
                    .append(StringUtil.escapeXmlEntities(name)).append("</text>\n");
        }
    }

    private void legend(StringBuilder svg, FontMetrics metrics) {
        final int height = rowHeight(metrics);
        final int top = HEIGHT - height;
        final int swatch = JBUI.scale(SWATCH);
        int x = JBUI.scale(GAP);
        for (MapTexts.LegendEntry entry : MapTexts.legend(data.hasThresholds(), used())) {
            svg.append("<rect x=\"").append(x).append("\" y=\"").append(top + (height - swatch) / 2)
                    .append("\" width=\"").append(swatch).append("\" height=\"").append(swatch).append("\" fill=\"")
                    .append(ChartTheme.hex(ChartTheme.color(entry.fill()))).append("\"/>\n");
            x += swatch + JBUI.scale(SWATCH_GAP);
            if (!entry.text().isEmpty()) {
                svg.append("<text x=\"").append(x).append("\" y=\"")
                        .append(top + (height - metrics.getHeight()) / 2 + metrics.getAscent())
                        .append("\" fill=\"").append(ChartTheme.hex(UIUtil.getLabelForeground())).append("\">")
                        .append(StringUtil.escapeXmlEntities(entry.text())).append("</text>\n");
                x += metrics.stringWidth(entry.text());
            }
            x += JBUI.scale(GAP);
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
            return ChartExport.super.prepare(format);
        }
        final BufferedImage image = image();
        return file -> Files.write(file, encode(image));
    }

    // Creates and paints Swing components: call it in the EDT
    private @NotNull BufferedImage image() {
        final Font font = JBFont.label();
        final FontMetrics metrics = metricsOf(font);
        final int mapHeight = mapHeight(metrics);
        final int legendHeight = rowHeight(metrics);
        final TreemapPanel map = new TreemapPanel(data, view, name -> true, name -> true);
        final JComponent legend = TreemapPanel.legend(MapTexts.legend(data.hasThresholds(), used()), true);
        map.setFont(font);
        map.setSize(WIDTH, mapHeight);
        legend.setSize(WIDTH, legendHeight);
        legend.doLayout();
        legend.validate();
        final BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        final Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(UIUtil.getPanelBackground());
            graphics.fillRect(0, 0, WIDTH, HEIGHT);
            if (caption != null) {
                graphics.setFont(font);
                graphics.setColor(UIUtil.getLabelForeground());
                graphics.drawString(caption, JBUI.scale(GAP),
                        (captionHeight(metrics) - metrics.getHeight()) / 2 + metrics.getAscent());
            }
            final Graphics2D above = (Graphics2D) graphics.create(0, captionHeight(metrics), WIDTH, mapHeight);
            try {
                map.paint(above);
            } finally {
                above.dispose();
            }
            final Graphics2D below = (Graphics2D) graphics.create(0, HEIGHT - legendHeight, WIDTH, legendHeight);
            try {
                legend.paint(below);
            } finally {
                below.dispose();
            }
        } finally {
            graphics.dispose();
        }
        return image;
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
