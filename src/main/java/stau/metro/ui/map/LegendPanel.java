package stau.metro.ui.map;

import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import stau.metro.ui.LiteralText;

import javax.swing.*;
import java.awt.*;

/// What the colors of the map mean, in one row: the scale between its real ends, and each color that has a name.
final class LegendPanel extends JPanel {

    LegendPanel(@NotNull MapLegend legend) {
        super(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        final MapLegend.Scale scale = legend.scale();
        if (scale != null) {
            add(text(scale.low(), 0));
            for (int i = 0; i < scale.steps().size(); i++) {
                final JBLabel step = swatch(scale.steps().get(i));
                step.setBorder(JBUI.Borders.emptyLeft(i == 0 ? 5 : 1));
                add(step);
            }
            add(text(scale.high(), 5));
        }
        for (MapLegend.Entry entry : legend.entries()) {
            final JBLabel label = swatch(entry);
            label.setText(entry.text());
            label.setIconTextGap(JBUI.scale(5));
            label.setBorder(JBUI.Borders.emptyLeft(getComponentCount() == 0 ? 0 : 12));
            add(label);
        }
    }

    private static JBLabel text(String text, int gap) {
        final JBLabel label = new JBLabel(text);
        label.setBorder(JBUI.Borders.emptyLeft(gap));
        return label;
    }

    private static JBLabel swatch(MapLegend.Entry entry) {
        final JBLabel label = new JBLabel(new Swatch(entry.fill()));
        if (entry.detail() != null) {
            LiteralText.setToolTip(label, entry.detail());
        }
        return label;
    }

    /// A square of the color of a fill in the current theme, with the mark or the outline it has in the map
    private record Swatch(@NotNull MapFill fill) implements Icon {

        private static final int SIZE = 12;

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            final Color color = MapPalette.color(fill);
            g.setColor(color);
            g.fillRect(x, y, getIconWidth(), getIconHeight());
            final Color outline = MapPalette.outline(fill);
            if (outline != null) {
                g.setColor(outline);
                g.drawRect(x, y, getIconWidth() - 1, getIconHeight() - 1);
            }
            final Polygon mark = MapMark.of(fill, x, y, getIconWidth(), getIconHeight());
            if (mark != null) {
                g.setColor(MapPalette.textOn(color));
                g.fillPolygon(mark);
            }
        }

        @Override
        public int getIconWidth() {
            return JBUI.scale(SIZE);
        }

        @Override
        public int getIconHeight() {
            return JBUI.scale(SIZE);
        }
    }
}
