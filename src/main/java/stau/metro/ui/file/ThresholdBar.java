package stau.metro.ui.file;

import com.intellij.ui.JBColor;
import com.intellij.util.ui.GraphicsUtil;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Aggregation;
import stau.metro.editor.LiveValue;
import stau.metro.profile.Side;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.ui.ChartColors;

import javax.swing.JComponent;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.util.List;

/// A slim bar with the value of a metric against its thresholds, which are marks across it: a value that has passed a
/// mark is beyond that threshold, whatever the colours. The scale depends on the thresholds alone, so the bar only
/// grows or shrinks with the value while the code is edited. A value beyond the end of the scale fills the bar, which
/// then ends in a point.
final class ThresholdBar extends JComponent {

    private static final JBColor TRACK = JBColor.namedColor("ProgressBar.trackColor", new JBColor(0xDFE1E5, 0x43454A));
    // How far beyond the highest threshold the scale goes
    private static final double ROOM = 1.25;

    private @Nullable LiveValue shown = null;

    ThresholdBar() {
        setOpaque(false);
    }

    /// Shows the value; nothing for `null` or for one without thresholds.
    void show(@Nullable LiveValue value) {
        shown = value;
    }

    /// Where the scale ends for the thresholds: past the highest of those that a value should not go above. When all of
    /// them are for values that should not go below, at twice the highest, where a value is well clear of them, or at
    /// the whole for a share.
    static double end(@NotNull List<Limit> limits, boolean share) {
        final double above = highest(limits, Side.ABOVE);
        if (!Double.isNaN(above)) {
            return above > 0 ? above * ROOM : 1;
        }
        final double below = highest(limits, Side.BELOW);
        final double end = below > 0 ? below * 2 : 1;
        return share ? Math.min(1, end) : end;
    }

    private static double highest(List<Limit> limits, Side side) {
        return limits.stream().filter(limit -> limit.side() == side).mapToDouble(Limit::value).max().orElse(Double.NaN);
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(JBUI.scale(140), JBUI.scale(14));
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        final LiveValue value = shown;
        if (value == null || !value.isJudged() || getWidth() <= 0) {
            return;
        }
        final Graphics2D g = (Graphics2D) graphics.create();
        try {
            GraphicsUtil.setupAAPainting(g);
            paint(g, value);
        } finally {
            g.dispose();
        }
    }

    private void paint(Graphics2D g, LiveValue value) {
        final List<Limit> limits = value.assessment().limits();
        final double end = end(limits, value.metric().getAggregation() == Aggregation.RATIO);
        final double height = JBUI.scale(6);
        final double top = (getHeight() - height) / 2.0;
        final double width = getWidth() - 1;
        if (value.value() <= end) {
            g.setColor(TRACK);
            g.fill(new RoundRectangle2D.Double(0, top, width, height, height, height));
        }
        final double filled = width * Math.clamp(value.value() / end, 0, 1);
        if (filled > 0) {
            // an accepted value keeps its length and its marks, but not the colour of a problem
            g.setColor(ChartColors.zone(value.accepted() ? Severity.OK : value.assessment().severity()));
            final double thinnest = Math.max(filled, height / 2);
            if (value.value() > end) {
                g.fill(pointed(width, top, height));
            } else {
                g.fill(new RoundRectangle2D.Double(0, top, thinnest, height, height, height));
            }
        }
        final double mark = JBUI.scale(2);
        final double over = JBUI.scale(3);
        for (final Limit limit : limits) {
            final double x = Math.clamp(width * limit.value() / end, 0, Math.max(0, width - mark));
            // a gap in the colour of what is behind, so that the mark is told from the bar and from the track
            g.setColor(getBackground());
            g.fill(new Rectangle2D.Double(x - 1, top - over, mark + 2, height + 2 * over));
            g.setColor(ChartColors.limit(limit));
            g.fill(new Rectangle2D.Double(x, top - over, mark, height + 2 * over));
        }
    }

    // It goes on beyond the end: ">" instead of ")"
    private static Path2D pointed(double width, double top, double height) {
        final double point = height;
        final Path2D path = new Path2D.Double();
        path.moveTo(height / 2, top);
        path.lineTo(width - point, top);
        path.lineTo(width, top + height / 2);
        path.lineTo(width - point, top + height);
        path.lineTo(height / 2, top + height);
        path.quadTo(0, top + height, 0, top + height / 2);
        path.quadTo(0, top, height / 2, top);
        path.closePath();
        return path;
    }
}
