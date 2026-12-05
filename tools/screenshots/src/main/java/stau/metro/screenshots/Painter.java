package stau.metro.screenshots;

import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/// Paints windows and regions of windows to PNG files at twice their size, as the screenshots of the help are.
final class Painter {

    /// The images are at twice the size of the components, whatever the display
    private static final int SCALE = 2;
    /// The height of the title strip of a dialog when the window has no native title bar of its own to measure
    private static final int TITLE_STRIP = 28;
    private static final Color TITLE_COLOR = new Color(0x55, 0x55, 0x55);

    private Painter() {
    }

    /// Paints a whole window. A native title bar cannot be painted into an image, so its strip is filled with the
    /// background of the panels and the title is drawn in it, centred and bold. When the window has no native title bar
    /// (the dialogs of the IDE on macOS draw their own, transparent, at the top of the root pane), the title is drawn
    /// over the top of the root pane instead.
    static void window(@NotNull Window window, @NotNull String title, @NotNull Path file) {
        final Component content = window instanceof RootPaneContainer container ? container.getRootPane() : window;
        final Insets insets = window.getInsets();
        final boolean nativeTitle = insets.top > 0;
        final int strip = nativeTitle ? insets.top : TITLE_STRIP;
        final int width = content.getWidth();
        final int height = content.getHeight() + (nativeTitle ? strip : 0);
        final BufferedImage image = new BufferedImage(width * SCALE, height * SCALE, BufferedImage.TYPE_INT_RGB);
        final Graphics2D g = image.createGraphics();
        try {
            g.scale(SCALE, SCALE);
            g.setColor(UIUtil.getPanelBackground());
            g.fillRect(0, 0, width, height);
            if (nativeTitle) {
                g.translate(0, strip);
                content.printAll(g);
                g.translate(0, -strip);
            } else {
                content.printAll(g);
                g.setColor(UIUtil.getPanelBackground());
                g.fillRect(0, 0, width, strip);
            }
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            final Font font = JBFont.label().asBold();
            g.setFont(font);
            g.setColor(TITLE_COLOR);
            final FontMetrics metrics = g.getFontMetrics();
            g.drawString(title, (width - metrics.stringWidth(title)) / 2,
                    (strip - metrics.getHeight()) / 2 + metrics.getAscent());
        } finally {
            g.dispose();
        }
        write(image, file);
    }

    /// Paints a region of the window that holds `component`: its bounds grown by `margin` on every side, so that what
    /// surrounds it (the gap around an island of the IDE frame) is in the image too.
    static void region(@NotNull JComponent component, int margin, @NotNull Path file) {
        final JComponent root = SwingUtilities.getRootPane(component);
        final Rectangle bounds = SwingUtilities.convertRectangle(component.getParent(), component.getBounds(), root);
        bounds.grow(margin, margin);
        final BufferedImage image =
                new BufferedImage(bounds.width * SCALE, bounds.height * SCALE, BufferedImage.TYPE_INT_RGB);
        final Graphics2D g = image.createGraphics();
        try {
            g.scale(SCALE, SCALE);
            g.translate(-bounds.x, -bounds.y);
            g.setClip(bounds);
            root.printAll(g);
        } finally {
            g.dispose();
        }
        write(image, file);
    }

    private static void write(@NotNull BufferedImage image, @NotNull Path file) {
        try {
            Files.createDirectories(file.getParent());
            ImageIO.write(image, "png", file.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
