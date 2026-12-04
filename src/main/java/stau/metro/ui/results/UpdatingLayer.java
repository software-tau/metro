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

/// The loading state of the results: while they are being updated, a veil over them and, in its middle, a spinner
/// and a line that says so. It does not take the input, so the results under it stay usable until the new ones
/// replace them. Nothing to dispose: the spinner animates only while it is painted.
final class UpdatingLayer extends LayerUI<JComponent> {

    private static final float VEIL_ALPHA = 0.6f;

    private final Icon spinner = new AnimatedIcon.Default();
    private @Nullable @Nls String text = null;

    /// @param text what the line says, or null when the results are not being updated
    void setText(@NotNull JLayer<?> layer, @Nullable @Nls String text) {
        this.text = text;
        layer.getAccessibleContext().setAccessibleDescription(text);
        layer.repaint();
    }

    /// @return what the line says, or null when the results are not being updated
    @Nullable @Nls String getText() {
        return text;
    }

    @Override
    public void paint(Graphics g, JComponent c) {
        super.paint(g, c);
        final String line = text;
        if (line == null) {
            return;
        }
        final Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setComposite(AlphaComposite.SrcOver.derive(VEIL_ALPHA));
            g2.setColor(UIUtil.getPanelBackground());
            g2.fillRect(0, 0, c.getWidth(), c.getHeight());
            g2.setComposite(AlphaComposite.SrcOver);
            GraphicsUtil.setupAntialiasing(g2);
            g2.setFont(JBFont.label());
            g2.setColor(UIUtil.getLabelForeground());
            final FontMetrics metrics = g2.getFontMetrics();
            final int gap = JBUI.scale(6);
            final int width = spinner.getIconWidth() + gap + metrics.stringWidth(line);
            final int x = (c.getWidth() - width) / 2;
            spinner.paintIcon(c, g2, x, (c.getHeight() - spinner.getIconHeight()) / 2);
            g2.drawString(line, x + spinner.getIconWidth() + gap,
                    (c.getHeight() - metrics.getHeight()) / 2 + metrics.getAscent());
        } finally {
            g2.dispose();
        }
    }
}
