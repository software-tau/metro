package stau.metro.ui.charts;

import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.GraphicsUtil;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.ui.LiteralText;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.LeftEllipsis;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/// The map: one rectangle per element, sized by its lines and colored by its fill, inside its groups. Painted
/// with Swing alone.
///
/// What is beyond the error threshold has a marked corner, so that it is seen without its color.
///
/// With the mouse: a tooltip, a click selects a rectangle, a double click on a package or file (its title) zooms
/// into it, and on an element asks the results table for it.
///
/// With the keyboard, which the panel has when it is focused, the way of a tree: the arrows move between the
/// rectangles of the group shown, Enter goes into a package or file, or opens the code of an element in the editor,
/// Shift+Enter selects the element in the results table, Escape comes out of a group, and Home and End go to the
/// largest and the smallest. The focus is drawn as a ring, and read as the description of the map.
class TreemapPanel extends JPanel {

    private static final int MIN_LABEL_WIDTH = 40;
    private static final int GAP_FROM = 3;
    private static final int RING = 2;
    // The side of the marked corner of a rectangle beyond the error threshold, and the least that can be seen
    private static final int MARK = 7;
    private static final int MIN_MARK = 3;

    private final ChartData data;
    private final MapNavigation navigation;
    private final Predicate<String> navigator;
    private final Predicate<String> opener;
    private final List<Runnable> viewListeners = new ArrayList<>();
    private @Nullable MapLayout layout;
    private @Nullable MapGroup layoutView;
    private int layoutWidth = -1;
    private int layoutHeight = -1;
    private @Nullable String selected;

    /// @param navigator selects an element in the results table; false when it is no longer there
    /// @param opener    opens the code of an element in the editor; false when it is no longer there
    TreemapPanel(@NotNull ChartData data, @NotNull MapGroup root, @NotNull Predicate<String> navigator,
                 @NotNull Predicate<String> opener) {
        this(data, new MapNavigation(root), navigator, opener);
    }

    /// @param navigation where the user is in the map, which a map built again, as after a theme change, keeps
    TreemapPanel(@NotNull ChartData data, @NotNull MapNavigation navigation, @NotNull Predicate<String> navigator,
                 @NotNull Predicate<String> opener) {
        super(null);
        this.data = data;
        this.navigation = navigation;
        this.navigator = navigator;
        this.opener = opener;
        getAccessibleContext().setAccessibleName(MapTexts.accessibleName(data));
        describe();
        setFocusable(true);
        ToolTipManager.sharedInstance().registerComponent(this);
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) {
                    click(e.getX(), e.getY(), e.getClickCount());
                }
            }
        });
        addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                navigation.focusFirst();
                syncSelection();
                describe();
                repaint();
            }

            @Override
            public void focusLost(FocusEvent e) {
                repaint();
            }
        });
        bindKeys();
    }

    private void bindKeys() {
        final InputMap keys = getInputMap(WHEN_FOCUSED);
        final ActionMap actions = getActionMap();
        for (MapNavigation.Direction direction : MapNavigation.Direction.values()) {
            final String name = direction.name();
            bind(keys, actions, name, "map." + name, e -> move(direction));
            bind(keys, actions, "KP_" + name, "map." + name, e -> move(direction));
        }
        bind(keys, actions, "ENTER", "map.enter", e -> enter());
        bind(keys, actions, "shift ENTER", "map.select", e -> selectInResultsTable());
        bind(keys, actions, "HOME", "map.first", e -> moveToEnd(false));
        bind(keys, actions, "END", "map.last", e -> moveToEnd(true));
        // Escape closes the dialog unless the map is zoomed, where it comes out of the group; a disabled action
        // does not take the key
        keys.put(KeyStroke.getKeyStroke("ESCAPE"), "map.out");
        actions.put("map.out", new AbstractAction() {
            @Override
            public boolean isEnabled() {
                return navigation.isZoomed();
            }

            @Override
            public void actionPerformed(ActionEvent e) {
                zoomOut();
            }
        });
    }

    private static void bind(InputMap keys, ActionMap actions, @NonNls String key, @NonNls String name,
                             java.util.function.Consumer<ActionEvent> action) {
        keys.put(KeyStroke.getKeyStroke(key), name);
        if (actions.get(name) == null) {
            actions.put(name, new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    action.accept(e);
                }
            });
        }
    }

    private int titleHeight() {
        return getFontMetrics(getFont()).getHeight() + JBUI.scale(4);
    }

    /// @return the layout of the group shown and the size the component has now, computed once for each
    @NotNull MapLayout layoutNow() {
        final int width = getWidth();
        final int height = getHeight();
        final MapGroup view = navigation.view();
        if (layout == null || view != layoutView || width != layoutWidth || height != layoutHeight) {
            layout = MapLayout.of(view, width, height, titleHeight());
            layoutView = view;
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
        if (cell != null) {
            return MapTexts.tooltip(data, cell.item());
        }
        final MapLayout.Box title = layoutNow().titleAt(x, y);
        return title == null ? null : LiteralText.html(MapTexts.groupTitle(title.group()));   // it may be cut
    }

    /// What a click of the left button does. One click selects the element at the point, or nothing outside the
    /// rectangles, and gives the keyboard the rectangle it hit when that is one of the shown group, as the title of a
    /// package or file is. A double click on a title zooms into its group; on an element it asks the results table
    /// for it, and warns when it is no longer there. The clicks that follow a double click do nothing: the map under
    /// them may be another one.
    void click(int x, int y, int clickCount) {
        if (clickCount > 2) {
            return;
        }
        final MapLayout now = layoutNow();
        final MapLayout.Cell cell = now.cellAt(x, y);
        final MapLayout.Box title = now.titleAt(x, y);
        final String name = cell == null ? null : cell.item().element().name();
        if (clickCount == 2 && title != null && zoomTo(title.group())) {
            return;
        }
        if (clickCount == 1 || name != null) {
            selected = name;
            // the keyboard goes to the rectangle hit when it is one of the group shown, and starts again otherwise
            navigation.focus(null);
            navigation.focus(cell != null ? cell.item() : title != null ? title.group() : null);
            describe();
            requestFocusInWindow();
            repaint();
        }
        if (clickCount == 2 && name != null && !navigator.test(name)) {
            sayMissing(new Point(x, y), "charts.navigate.missing");
        }
    }

    /// @return the name of the selected element
    @Nullable String selected() {
        return selected;
    }

    /// @return what the keyboard is on: a rectangle of the group shown, or nothing yet
    @Nullable MapNode focus() {
        return navigation.focus();
    }

    /// @return the group the map shows
    @NotNull MapGroup view() {
        return navigation.view();
    }

    /// @return the groups from the whole map to the one shown
    @NotNull List<MapGroup> viewPath() {
        return navigation.path();
    }

    boolean canZoomOut() {
        return navigation.isZoomed();
    }

    /// Calls the listener when the group shown changes
    void addViewListener(@NotNull Runnable listener) {
        viewListeners.add(listener);
    }

    /// An arrow: the keyboard goes to the neighbour in that direction
    void move(@NotNull MapNavigation.Direction direction) {
        if (navigation.move(direction, layoutNow())) {
            focusChanged();
        }
    }

    /// Home and End: the keyboard goes to the largest rectangle, or the smallest
    void moveToEnd(boolean last) {
        navigation.focusEnd(last);
        focusChanged();
    }

    /// Enter: into the package or file the keyboard is on, or the code of the element in the editor, and a warning
    /// when that is no longer there
    void enter() {
        if (navigation.zoomIn()) {
            viewChanged();
            return;
        }
        if (navigation.focus() instanceof MapItem item) {
            if (!opener.test(item.element().name())) {
                sayMissing(centreOf(item), "charts.map.code.missing");
            }
        }
    }

    /// Shift+Enter: the element the keyboard is on, selected in the results table, as a double click does
    void selectInResultsTable() {
        if (navigation.focus() instanceof MapItem item && !navigator.test(item.element().name())) {
            sayMissing(centreOf(item), "charts.navigate.missing");
        }
    }

    /// Escape: out of the group shown, which has the keyboard then
    ///
    /// @return false when the whole map is shown
    boolean zoomOut() {
        if (!navigation.zoomOut()) {
            return false;
        }
        viewChanged();
        return true;
    }

    private boolean zoomTo(MapGroup group) {
        if (!navigation.zoomTo(group)) {
            return false;
        }
        viewChanged();
        return true;
    }

    private void focusChanged() {
        syncSelection();
        describe();
        repaint();
    }

    private void viewChanged() {
        layout = null;
        syncSelection();
        describe();
        repaint();
        for (Runnable listener : List.copyOf(viewListeners)) {
            listener.run();
        }
    }

    // The element the keyboard is on is the selected one; on a group, none is
    private void syncSelection() {
        selected = navigation.focus() instanceof MapItem item ? item.element().name() : null;
    }

    // What a screen reader says of the map: the node the keyboard is on, or the map
    private void describe() {
        final MapNode focus = navigation.focus();
        getAccessibleContext().setAccessibleDescription(focus == null
                ? MapTexts.accessibleDescription(data, navigation.view())
                : MapTexts.focusDescription(data, focus));
    }

    private @NotNull Point centreOf(@NotNull MapItem item) {
        final MapLayout.Rect rect = layoutNow().rectOf(item);
        return rect == null ? new Point(getWidth() / 2, getHeight() / 2)
                : new Point((int) rect.centreX(), (int) rect.centreY());
    }

    /// Says an element is no longer where it was asked for, as the other tabs do. A test overrides it.
    ///
    /// @param key the text of the bundle
    void sayMissing(@NotNull Point at, @NonNls @NotNull String key) {
        RankingTable.sayMissing(new RelativePoint(this, at), key);
    }

    /// @return whether the ring of the focus is drawn: when the panel has the focus of the keyboard
    boolean isFocusShown() {
        return hasFocus();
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
            for (int inset = 0; inset < RING; inset++) {
                g.drawRect(x + inset, y + inset, Math.max(0, width - 1 - 2 * inset),
                        Math.max(0, height - 1 - 2 * inset));
            }
        }
        final MapNode focus = navigation.focus();
        final MapLayout.Rect rect = focus == null || !isFocusShown() ? null : layoutNow().rectOf(focus);
        if (rect != null) {
            paintFocus(g, rect);
        }
    }

    // A ring of two rings, the colour of the text and the one of the background, which one of them is seen on any fill
    private static void paintFocus(Graphics g, MapLayout.Rect rect) {
        final int x = (int) Math.round(rect.x());
        final int y = (int) Math.round(rect.y());
        final int width = (int) Math.round(rect.x() + rect.width()) - x;
        final int height = (int) Math.round(rect.y() + rect.height()) - y;
        for (int inset = 0; inset < 2 * RING; inset++) {
            g.setColor(inset < RING ? UIUtil.getLabelForeground() : UIUtil.getPanelBackground());
            g.drawRect(x + inset, y + inset, Math.max(0, width - 1 - 2 * inset), Math.max(0, height - 1 - 2 * inset));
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

        // Cut at the start when it does not fit: the packages of a project are alike there
        private void paintTitle(MapLayout.Box box) {
            final int x = (int) Math.round(box.x());
            final int y = (int) Math.round(box.y());
            final int width = (int) Math.round(box.x() + box.width()) - x;
            final Graphics title = g.create(x, y, width, titleHeight);
            try {
                title.setColor(UIUtil.getLabelForeground());
                title.drawString(LeftEllipsis.fit(MapTexts.groupTitle(box.group()), width - 2 * margin,
                                metrics::stringWidth), margin,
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
            final int mark = cell.item().fill() == MapFill.ERROR
                    ? Math.min(JBUI.scale(MARK), Math.min(width, height)) : 0;
            g.setColor(texts[fill]);
            if (width >= JBUI.scale(MIN_LABEL_WIDTH) && metrics.getHeight() + 2 * margin <= height) {
                // the mark is over the line of the text, so it takes none of its width
                g.drawString(cutEnd(cell.item().shortName(), width - 2 * margin, metrics), x + margin,
                        y + margin + metrics.getAscent());
            }
            if (mark >= MIN_MARK) {
                paintMark(g, x, y, width, mark);
            }
        }

        private boolean meetsClip(double x, double y, double width, double height) {
            return x < clip.x + clip.width && x + width > clip.x && y < clip.y + clip.height && y + height > clip.y;
        }
    }

    /// @return the name, or the start of it that fits in the width with an ellipsis; empty when nothing fits
    static @NotNull String cutEnd(@NotNull String name, int width, @NotNull FontMetrics metrics) {
        if (metrics.stringWidth(name) <= width) {
            return name;
        }
        for (int end = name.length() - 1; end > 0; end--) {
            final String cut = name.substring(0, end) + "…";
            if (metrics.stringWidth(cut) <= width) {
                return cut;
            }
        }
        return "";
    }

    // The corner of what is beyond the error threshold, for who does not tell its color from the others
    private static void paintMark(Graphics g, int x, int y, int width, int size) {
        g.fillPolygon(new int[]{x + width - size, x + width, x + width}, new int[]{y, y, y + size}, 3);
    }

    /// The legend of the zones, or of the tones, that goes below the map.
    ///
    /// @param marked whether what is beyond the error threshold has its corner marked, as in the map
    static @NotNull JComponent legend(@NotNull List<MapTexts.LegendEntry> entries, boolean marked) {
        final JPanel legend = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), JBUI.scale(2)));
        for (MapTexts.LegendEntry entry : entries) {
            legend.add(new JBLabel(entry.text(),
                    new Swatch(entry.fill(), marked && entry.fill() == MapFill.ERROR), SwingConstants.LEFT));
        }
        return legend;
    }

    /// A square of the colour of a fill, in the current theme, with the corner marked or not
    private record Swatch(@NotNull MapFill fill, boolean marked) implements Icon {

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            final Color color = ChartTheme.color(fill);
            g.setColor(color);
            g.fillRect(x, y, getIconWidth(), getIconHeight());
            if (marked) {
                g.setColor(ChartTheme.textOn(color));
                paintMark(g, x, y, getIconWidth(), JBUI.scale(MARK) - 1);
            }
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
