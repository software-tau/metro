package stau.metro.ui.charts;

import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.GraphicsUtil;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.ui.results.ChartData;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.function.Predicate;

/// The map: one rectangle per element, sized by its lines and coloured by its fill, inside its groups. Painted
/// with Swing alone. The mouse gives a tooltip, selects with a click and asks the results table for the element
/// with a double click; the keyboard does not reach it.
class TreemapPanel extends JPanel {

    private static final int MIN_LABEL_WIDTH = 40;
    private static final int GAP_FROM = 3;

    private final ChartData data;
    private final MapGroup root;
    private final Predicate<String> navigator;
    private @Nullable MapLayout layout;
    private int layoutWidth = -1;
    private int layoutHeight = -1;
    private @Nullable String selected;

    TreemapPanel(@NotNull ChartData data, @NotNull MapGroup root, @NotNull Predicate<String> navigator) {
        super(null);
        this.data = data;
        this.root = root;
        this.navigator = navigator;
        getAccessibleContext().setAccessibleName(MapTexts.accessibleName(data));
        getAccessibleContext().setAccessibleDescription(MapTexts.accessibleDescription(data, root));
        setFocusable(false);
        ToolTipManager.sharedInstance().registerComponent(this);
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) {
                    click(e.getX(), e.getY(), e.getClickCount());
                }
            }
        });
    }

    private int titleHeight() {
        return getFontMetrics(getFont()).getHeight() + JBUI.scale(4);
    }

    /// @return the layout of the size the component has now, computed once per size
    @NotNull MapLayout layoutNow() {
        final int width = getWidth();
        final int height = getHeight();
        if (layout == null || width != layoutWidth || height != layoutHeight) {
            layout = MapLayout.of(root, width, height, titleHeight());
            layoutWidth = width;
            layoutHeight = height;
        }
        return layout;
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        return tooltipAt(event.getX(), event.getY());
    }

    @Nullable String tooltipAt(int x, int y) {
        final MapLayout.Cell cell = layoutNow().cellAt(x, y);
        return cell == null ? null : MapTexts.tooltip(data, cell.item());
    }

    /// What a click of the left button does: one click selects the element at the point, or nothing outside the
    /// rectangles; two ask the results table for it, and warn when it is no longer there
    void click(int x, int y, int clickCount) {
        final MapLayout.Cell cell = layoutNow().cellAt(x, y);
        final String name = cell == null ? null : cell.item().element().name();
        if (clickCount == 1 || name != null) {
            selected = name;
            repaint();
        }
        if (clickCount >= 2 && name != null && !navigator.test(name)) {
            sayMissing(new Point(x, y));
        }
    }

    /// @return the name of the selected element
    @Nullable String selected() {
        return selected;
    }

    /// Says the element is no longer in the results table, as the other tabs do. A test overrides it.
    void sayMissing(@NotNull Point at) {
        RankingTable.sayMissing(new RelativePoint(this, at));
    }

    @Override
    protected void paintComponent(Graphics g) {
        g.setColor(UIUtil.getPanelBackground());
        g.fillRect(0, 0, getWidth(), getHeight());
        GraphicsUtil.setupAntialiasing(g);
        final MapFill[] fills = MapFill.values();
        final Color[] colours = new Color[fills.length];
        final Color[] texts = new Color[fills.length];
        for (MapFill fill : fills) {
            colours[fill.ordinal()] = ChartTheme.color(fill);
            texts[fill.ordinal()] = ChartTheme.textOn(colours[fill.ordinal()]);
        }
        final Painter painter = new Painter(g, colours, texts);
        painter.paint(layoutNow().root());
        final MapLayout.Cell cell = selected == null ? null : layoutNow().cellOf(selected);
        if (cell != null) {
            g.setColor(UIUtil.getLabelForeground());
            final int x = (int) Math.round(cell.x());
            final int y = (int) Math.round(cell.y());
            final int width = (int) Math.round(cell.x() + cell.width()) - x;
            final int height = (int) Math.round(cell.y() + cell.height()) - y;
            for (int inset = 0; inset < 2; inset++) {
                g.drawRect(x + inset, y + inset, Math.max(0, width - 1 - 2 * inset),
                        Math.max(0, height - 1 - 2 * inset));
            }
        }
    }

    /// Paints the boxes and cells that meet the clip, with the colours resolved once
    private final class Painter {
        private final Graphics g;
        private final Color[] colours;
        private final Color[] texts;
        private final Rectangle clip;
        private final FontMetrics metrics;
        private final int margin = JBUI.scale(3);
        private final int titleHeight = titleHeight();

        Painter(Graphics g, Color[] colours, Color[] texts) {
            this.g = g;
            this.colours = colours;
            this.texts = texts;
            final Rectangle bounds = g.getClipBounds();
            clip = bounds == null ? new Rectangle(0, 0, getWidth(), getHeight()) : bounds;
            metrics = g.getFontMetrics(getFont());
            g.setFont(getFont());
        }

        void paint(MapLayout.Box box) {
            if (!meetsClip(box.x(), box.y(), box.width(), box.height())) {
                return;
            }
            if (box.titled()) {
                paintTitle(box);
            }
            for (MapLayout.Box child : box.boxes()) {
                paint(child);
            }
            for (MapLayout.Cell cell : box.cells()) {
                paint(cell);
            }
        }

        private void paintTitle(MapLayout.Box box) {
            final int x = (int) Math.round(box.x());
            final int y = (int) Math.round(box.y());
            final int width = (int) Math.round(box.x() + box.width()) - x;
            final Graphics title = g.create(x, y, width, titleHeight);
            try {
                title.setColor(UIUtil.getLabelForeground());
                title.drawString(MapTexts.groupTitle(box.group()), margin,
                        (titleHeight - metrics.getHeight()) / 2 + metrics.getAscent());
            } finally {
                title.dispose();
            }
        }

        private void paint(MapLayout.Cell cell) {
            if (cell.width() < 1 || cell.height() < 1
                    || !meetsClip(cell.x(), cell.y(), cell.width(), cell.height())) {
                return;
            }
            final int x = (int) Math.round(cell.x());
            final int y = (int) Math.round(cell.y());
            int width = (int) Math.round(cell.x() + cell.width()) - x;
            int height = (int) Math.round(cell.y() + cell.height()) - y;
            if (width >= GAP_FROM) {
                width--;
            }
            if (height >= GAP_FROM) {
                height--;
            }
            final int fill = cell.item().fill().ordinal();
            g.setColor(colours[fill]);
            g.fillRect(x, y, width, height);
            if (width >= JBUI.scale(MIN_LABEL_WIDTH) && metrics.getHeight() + 2 * margin <= height) {
                final String name = cell.item().shortName();
                if (metrics.stringWidth(name) + 2 * margin <= width) {
                    g.setColor(texts[fill]);
                    g.drawString(name, x + margin, y + margin + metrics.getAscent());
                }
            }
        }

        private boolean meetsClip(double x, double y, double width, double height) {
            return x < clip.x + clip.width && x + width > clip.x && y < clip.y + clip.height && y + height > clip.y;
        }
    }

    /// @return the legend that goes below the map
    static @NotNull JComponent legend(@NotNull List<MapTexts.LegendEntry> entries) {
        final JPanel legend = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), JBUI.scale(2)));
        for (MapTexts.LegendEntry entry : entries) {
            final JBLabel label = new JBLabel(entry.text(), new Swatch(entry.fill()), SwingConstants.LEFT);
            legend.add(label);
        }
        return legend;
    }

    /// A square of the colour of a fill, in the current theme
    private record Swatch(@NotNull MapFill fill) implements Icon {

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            g.setColor(ChartTheme.color(fill));
            g.fillRect(x, y, getIconWidth(), getIconHeight());
        }

        @Override
        public int getIconWidth() {
            return JBUI.scale(10);
        }

        @Override
        public int getIconHeight() {
            return JBUI.scale(10);
        }
    }
}
