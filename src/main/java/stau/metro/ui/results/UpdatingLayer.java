package stau.metro.ui.results;

import com.intellij.ui.AnimatedIcon;
import com.intellij.util.ui.GraphicsUtil;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import javax.swing.plaf.LayerUI;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/// The loading state of the results: while they are being updated, a veil over them, or over some areas of them, and,
/// in the middle of each, a spinner and a line that says so. It does not take the input, so the results under it stay
/// usable until the new ones replace them. Nothing to dispose: the spinner animates only while it is painted.
final class UpdatingLayer extends LayerUI<JComponent> {

    private static final float VEIL_ALPHA = 0.6f;

    private final Icon spinner = new AnimatedIcon.Default();
    private @Nullable @Nls String text = null;
    private List<? extends Component> areas = List.of();

    /// @param text  what the line says, or null when the results are not being updated
    /// @param areas the components of the layer that the veil covers, only those of them that are visible; none for
    ///              the whole layer
    void setText(@NotNull JLayer<?> layer, @Nullable @Nls String text, @NotNull List<? extends Component> areas) {
        this.text = text;
        this.areas = List.copyOf(areas);
        layer.getAccessibleContext().setAccessibleDescription(text);
        layer.repaint();
    }

    /// @return what the line says, or null when the results are not being updated
    @Nullable @Nls String getText() {
        return text;
    }

    /// @return the rectangles of the layer that the veil covers now, in its coordinates: none when the results are not
    ///         being updated, the whole layer, or the areas of it that are visible, as that of a tab not selected is not
    @NotNull List<Rectangle> veiled(@NotNull JComponent c) {
        if (text == null) {
            return List.of();
        }
        if (areas.isEmpty()) {
            return List.of(new Rectangle(0, 0, c.getWidth(), c.getHeight()));
        }
        final List<Rectangle> veiled = new ArrayList<>(areas.size());
        for (Component area : areas) {
            if (isVisibleIn(area, c)) {
                veiled.add(SwingUtilities.convertRectangle(area.getParent(), area.getBounds(), c));
            }
        }
        return veiled;
    }

    // Whether the area and its parents up to the layer are visible
    private static boolean isVisibleIn(@NotNull Component area, @NotNull JComponent c) {
        for (Component component = area; component != c; component = component.getParent()) {
            if (component == null || !component.isVisible()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void paint(Graphics g, JComponent c) {
        super.paint(g, c);
        final String line = text;
        if (line == null) {
            return;
        }
        for (Rectangle veiled : veiled(c)) {
            final Graphics2D g2 = (Graphics2D) g.create();
            try {
                // The line and the spinner of a small area do not spill over what it leaves clear
                g2.clipRect(veiled.x, veiled.y, veiled.width, veiled.height);
                g2.setComposite(AlphaComposite.SrcOver.derive(VEIL_ALPHA));
                g2.setColor(UIUtil.getPanelBackground());
                g2.fillRect(veiled.x, veiled.y, veiled.width, veiled.height);
                g2.setComposite(AlphaComposite.SrcOver);
                GraphicsUtil.setupAntialiasing(g2);
                g2.setFont(JBFont.label());
                g2.setColor(UIUtil.getLabelForeground());
                final FontMetrics metrics = g2.getFontMetrics();
                final int gap = JBUI.scale(6);
                final int width = spinner.getIconWidth() + gap + metrics.stringWidth(line);
                final int x = veiled.x + (veiled.width - width) / 2;
                spinner.paintIcon(c, g2, x, veiled.y + (veiled.height - spinner.getIconHeight()) / 2);
                g2.drawString(line, x + spinner.getIconWidth() + gap,
                        veiled.y + (veiled.height - metrics.getHeight()) / 2 + metrics.getAscent());
            } finally {
                g2.dispose();
            }
        }
    }
}
