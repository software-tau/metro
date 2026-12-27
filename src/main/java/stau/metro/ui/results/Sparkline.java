package stau.metro.ui.results;

import com.intellij.ui.scale.JBUIScale;
import com.intellij.util.ui.GraphicsUtil;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;

import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.List;

/// A line of the size of a word through some values, from the lowest one at the bottom to the highest one at the top,
/// with a dot at the last one. It has no axis: a text beside it says the values that matter.
final class Sparkline implements Icon {

    private static final int WIDTH = 56;
    private static final int HEIGHT = 16;
    private static final float DOT = 2.5f;

    private final List<Integer> values;

    /// @param values two or more
    Sparkline(@NotNull List<Integer> values) {
        this.values = List.copyOf(values);
    }

    @Override
    public int getIconWidth() {
        return JBUI.scale(WIDTH);
    }

    @Override
    public int getIconHeight() {
        return JBUI.scale(HEIGHT);
    }

    /// @return where each value is drawn in an area of that size, with the room of the dot around it: at the same
    ///         distance from one another, as the runs in the chart of the evolution; equal values, in the middle
    static @NotNull List<Point2D> points(@NotNull List<Integer> values, double width, double height, double margin) {
        final double lowest = values.stream().mapToInt(Integer::intValue).min().orElse(0);
        final double range = values.stream().mapToInt(Integer::intValue).max().orElse(0) - lowest;
        final double step = values.size() < 2 ? 0 : (width - 2 * margin) / (values.size() - 1);
        final List<Point2D> points = new ArrayList<>(values.size());
        for (int i = 0; i < values.size(); i++) {
            final double share = range == 0 ? 0.5 : (values.get(i) - lowest) / range;
            points.add(new Point2D.Double(margin + i * step, height - margin - share * (height - 2 * margin)));
        }
        return points;
    }

    @Override
    public void paintIcon(Component c, Graphics g, int x, int y) {
        final Graphics2D g2 = (Graphics2D) g.create();
        try {
            GraphicsUtil.setupAntialiasing(g2);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g2.translate(x, y);
            final double radius = JBUIScale.scale(DOT);
            final List<Point2D> points = points(values, getIconWidth(), getIconHeight(), radius + 1);
            final Path2D line = new Path2D.Double();
            line.moveTo(points.get(0).getX(), points.get(0).getY());
            points.forEach(point -> line.lineTo(point.getX(), point.getY()));
            g2.setColor(UIUtil.getContextHelpForeground());
            g2.setStroke(new BasicStroke(JBUIScale.scale(1.5f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.draw(line);
            final Point2D last = points.get(points.size() - 1);
            g2.setColor(UIUtil.getLabelForeground());
            g2.fill(new Ellipse2D.Double(last.getX() - radius, last.getY() - radius, 2 * radius, 2 * radius));
        } finally {
            g2.dispose();
        }
    }
}
