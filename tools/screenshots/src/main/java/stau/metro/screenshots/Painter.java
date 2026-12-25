package stau.metro.screenshots;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.RepaintManager;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.TexturePaint;
import java.awt.Window;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/// Paints windows and regions of windows to PNG files at twice their size, as the screenshots of the help are.
final class Painter {

    private static final Logger LOG = Logger.getInstance(Painter.class);
    /// The images are at twice the size of the components, whatever the display
    private static final int SCALE = 2;
    /// The height of the title strip of a dialog when the window has no native title bar of its own to measure
    private static final int TITLE_STRIP = 28;
    private static final Color TITLE_COLOR = new Color(0x55, 0x55, 0x55);
    /// The corners of a popup, which the system rounds, and its shadow, which it draws
    private static final int POPUP_ARC = 16;
    private static final int POPUP_SHADOW = 6;

    private Painter() {
    }

    /// Paints a whole window. A native title bar cannot be painted into an image, so its strip is filled with the
    /// background of the panels and the title is drawn in it, centred and bold. When the window has no native title bar
    /// (the dialogs of the IDE on macOS draw their own, transparent, at the top of the root pane), the title is drawn
    /// over the top of the root pane instead.
    ///
    /// It is painted as on the screen, not printed: a printed table does not show its selected row, which is what the
    /// fields under it are about.
    ///
    /// @param popups the windows of the popups open over it, painted where they are
    static void window(@NotNull Window window, @NotNull String title, @NotNull List<Window> popups,
                       @NotNull Path file) {
        final JComponent content = ((RootPaneContainer) window).getRootPane();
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
                paintAsOnScreen(content, g);
                g.translate(0, -strip);
            } else {
                paintAsOnScreen(content, g);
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
            g.translate(0, nativeTitle ? strip : 0);
            popups(g, content, popups, new Rectangle(0, nativeTitle ? -strip : 0, width, height));
        } finally {
            g.dispose();
        }
        write(image, file);
    }

    /// Paints a region of the window that holds `component`: its bounds grown by `margin` on every side, so that what
    /// surrounds it (the gap around an island of the IDE frame) is in the image too.
    ///
    /// A table that is printed does not show its selected row, which the menu of a row needs: with popups, the region is
    /// painted as on the screen instead.
    ///
    /// @param popups the windows of the popups open over the window, painted where they are
    static void region(@NotNull JComponent component, int margin, @NotNull List<Window> popups, @NotNull Path file) {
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
            if (popups.isEmpty()) {
                root.printAll(g);
            } else {
                paintAsOnScreen(root, g);
                popups(g, root, popups, bounds);
            }
        } finally {
            g.dispose();
        }
        write(image, file);
    }

    private static void paintAsOnScreen(@NotNull JComponent root, @NotNull Graphics2D g) {
        final RepaintManager manager = RepaintManager.currentManager(root);
        final boolean buffered = manager.isDoubleBufferingEnabled();
        // Its buffer has the resolution of the display, not that of the image
        manager.setDoubleBufferingEnabled(false);
        try {
            root.paint(g);
        } finally {
            manager.setDoubleBufferingEnabled(buffered);
        }
    }

    // The windows of the popups, over the component that is being painted, with the round corners, the border and the
    // shadow that the system gives them. What is out of the image is not in it, which the log says
    private static void popups(@NotNull Graphics2D g, @NotNull Component base, @NotNull List<Window> popups,
                               @NotNull Rectangle painted) {
        final Point origin = base.getLocationOnScreen();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        for (Window popup : popups) {
            final Component content = popup instanceof RootPaneContainer container ? container.getRootPane() : popup;
            final Point at = content.getLocationOnScreen();
            final Rectangle bounds = new Rectangle(at.x - origin.x, at.y - origin.y, content.getWidth(),
                    content.getHeight());
            LOG.info("Screenshots: popup " + popup.getClass().getName() + " at " + bounds);
            if (!painted.contains(bounds)) {
                LOG.warn("Screenshots: the popup at " + bounds + " is not whole in the image, " + painted);
            }
            final BufferedImage image = new BufferedImage(bounds.width * SCALE, bounds.height * SCALE,
                    BufferedImage.TYPE_INT_RGB);
            final Graphics2D over = image.createGraphics();
            try {
                over.scale(SCALE, SCALE);
                over.setColor(UIUtil.getPanelBackground());
                over.fillRect(0, 0, bounds.width, bounds.height);
                content.printAll(over);
            } finally {
                over.dispose();
            }
            for (int grow = POPUP_SHADOW; grow > 0; grow--) {
                g.setColor(new Color(0, 0, 0, 6));
                g.fill(new RoundRectangle2D.Float(bounds.x - grow, bounds.y - grow + 2, bounds.width + 2 * grow,
                        bounds.height + 2 * grow, POPUP_ARC + 2 * grow, POPUP_ARC + 2 * grow));
            }
            final RoundRectangle2D outline = new RoundRectangle2D.Float(bounds.x, bounds.y, bounds.width,
                    bounds.height, POPUP_ARC, POPUP_ARC);
            g.setPaint(new TexturePaint(image, bounds));
            g.fill(outline);
            g.setColor(JBUI.CurrentTheme.Popup.borderColor(true));
            g.draw(outline);
        }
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
