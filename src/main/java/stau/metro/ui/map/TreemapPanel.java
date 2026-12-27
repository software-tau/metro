package stau.metro.ui.map;

import com.intellij.ide.ActivityTracker;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataSink;
import com.intellij.openapi.actionSystem.PlatformDataKeys;
import com.intellij.openapi.actionSystem.UiDataProvider;
import com.intellij.openapi.application.ReadAction;
import com.intellij.pom.Navigatable;
import com.intellij.ui.PopupHandler;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.util.ui.GraphicsUtil;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import com.intellij.util.ui.accessibility.AccessibleAnnouncerUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.WarningBalloon;

import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

/// The map: one rectangle per element, sized by its lines and colored by a [MapColoring], inside its groups. Painted
/// with Swing alone.
///
/// What is beyond a threshold has a mark ([MapMark]), and what has no value only an outline, so that they are told
/// without their color.
///
/// With the mouse: a tooltip, a click selects a rectangle, and a double click opens the code of an element or, on the
/// title of a package or file, zooms into it.
///
/// With the keyboard, which the panel has when it is focused, the way of a tree: the arrows move between the
/// rectangles of the group shown, Enter goes into a package or file, or opens the code of an element in the editor,
/// Shift+Enter selects the element in the results table, Escape comes out of a group, and Home and End go to the
/// largest and the smallest. The focus is drawn as a ring, and read as the description of the map; a screen reader is
/// told when it moves, as the arrows change nothing that it follows.
class TreemapPanel extends JPanel implements UiDataProvider {

    // The least width of a rectangle with a label, and the free space around the label
    static final int MIN_LABEL_WIDTH = 40;
    static final int MARGIN = 4;
    private static final int GAP_FROM = 3;
    private static final int RING = 2;

    /// What the panel does with an element besides selecting it.
    ///
    /// @param showInTable selects an element in the results table; false when it is no longer there
    /// @param open        opens the code of an element in the editor; false when it is no longer there
    /// @param locate      finds the code of an element, in a read action; null when it is no longer there
    record Actions(@NotNull Predicate<MapElement> showInTable, @NotNull Predicate<MapElement> open,
                   @NotNull java.util.function.Function<MapElement, @Nullable Navigatable> locate) {
    }

    private final Actions elementActions;
    private final List<Runnable> viewListeners = new ArrayList<>();
    private final List<Runnable> selectionListeners = new ArrayList<>();
    private @NotNull MapColoring coloring;
    private @NotNull MapNavigation navigation;
    private @Nullable MapLayout layout;
    private @Nullable MapGroup layoutView;
    private int layoutWidth = -1;
    private int layoutHeight = -1;
    private @Nullable MapElement selected;
    private @Nullable MapLayout.Cell hovered;

    /// @param navigation where the user is in the map
    TreemapPanel(@NotNull MapColoring coloring, @NotNull MapNavigation navigation, @NotNull Actions elementActions) {
        super(null);
        this.coloring = coloring;
        this.navigation = navigation;
        this.elementActions = elementActions;
        describe();
        setFocusable(true);
        ToolTipManager.sharedInstance().registerComponent(this);
        final MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && !e.isPopupTrigger()) {
                    click(e.getX(), e.getY(), e.getClickCount());
                }
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                hover(layoutNow().cellAt(e.getX(), e.getY()));
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hover(null);
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                if (selected == null) {
                    TreemapPanel.this.navigation.focusFirst();
                    syncSelection();
                }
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

    /// Shows other colors, or another map, whose navigation tells where the user is in it. The element selected stays
    /// so while the map has it.
    void show(@NotNull MapColoring newColoring, @NotNull MapNavigation newNavigation) {
        final boolean sameMap = newNavigation == navigation;
        coloring = newColoring;
        navigation = newNavigation;
        hovered = null;
        if (!sameMap) {
            layout = null;
            final MapElement known = selected;
            if (known != null
                    && navigation.view().allItems().stream().noneMatch(item -> item.element().equals(known))) {
                selected = null;
            }
        }
        viewChanged();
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
        // Escape goes to the editor unless the map is zoomed, where it comes out of the group; a disabled action does
        // not take the key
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
                             Consumer<ActionEvent> action) {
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

    /// Jump to Source and the other actions of the IDE on a piece of code find that of the element selected, and Show
    /// Context Menu opens the menu on it
    @Override
    public void uiDataSnapshot(@NotNull DataSink sink) {
        sink.set(PlatformDataKeys.CONTEXT_MENU_POINT, menuPoint());
        final MapElement element = selected;
        if (element != null) {
            sink.lazy(CommonDataKeys.NAVIGATABLE_ARRAY, () -> {
                final Navigatable target = ReadAction.computeBlocking(() -> elementActions.locate().apply(element));
                return target == null ? null : new Navigatable[]{target};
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
            hovered = null;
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
            return MapTexts.tooltip(coloring, cell.item());
        }
        final MapLayout.Box title = layoutNow().titleAt(x, y);
        return title == null ? null : MapTexts.tooltip(coloring, title.group());
    }

    // The rectangle under the mouse has a thin line around it: it is what a click takes
    private void hover(@Nullable MapLayout.Cell cell) {
        if (cell != hovered) {
            repaint(hovered);
            hovered = cell;
            repaint(hovered);
        }
    }

    private void repaint(@Nullable MapLayout.Cell cell) {
        if (cell != null) {
            repaint((int) cell.x(), (int) cell.y(), (int) Math.ceil(cell.width()) + 1,
                    (int) Math.ceil(cell.height()) + 1);
        }
    }

    /// What a click of the left button does. One click selects the element at the point, or nothing outside the
    /// rectangles, and gives the keyboard the rectangle it hit when that is one of the shown group, as the title of a
    /// package or file is. A double click on a title zooms into its group; on an element it opens its code, and warns
    /// when it is no longer there. The clicks that follow a double click do nothing: the map under them may be another
    /// one.
    void click(int x, int y, int clickCount) {
        if (clickCount > 2) {
            return;
        }
        final MapLayout now = layoutNow();
        final MapLayout.Cell cell = now.cellAt(x, y);
        final MapLayout.Box title = now.titleAt(x, y);
        final MapElement element = cell == null ? null : cell.item().element();
        if (clickCount == 2 && title != null && zoomTo(title.group())) {
            return;
        }
        if (clickCount == 1 || element != null) {
            select(element, cell != null ? cell.item() : title != null ? title.group() : null);
            requestFocusInWindow();
        }
        if (clickCount == 2 && element != null && !elementActions.open().test(element)) {
            sayMissing(new Point(x, y), "ui.code.missing");
        }
    }

    // The keyboard goes to the node when it is one of the group shown, and starts again otherwise
    private void select(@Nullable MapElement element, @Nullable MapNode node) {
        selected = element;
        navigation.focus(null);
        navigation.focus(node);
        selectionChanged();
    }

    /// Selects what is at the point for its context menu, unless it is selected already. The menu that the keyboard asks
    /// for, which opens at [#menuPoint()], is of what the keyboard is on: at that point of a group too small for a title
    /// there is one of its elements.
    ///
    /// @return the groups that the menu can zoom in, from the outer to the inner one
    @NotNull List<MapGroup> selectForMenu(int x, int y) {
        if (selected == null && navigation.focus() instanceof MapGroup group && menuPoint().equals(new Point(x, y))) {
            return List.of(group);
        }
        final MapLayout.Cell cell = layoutNow().cellAt(x, y);
        final MapLayout.Box title = layoutNow().titleAt(x, y);
        final MapElement element = cell == null ? null : cell.item().element();
        if (element == null || !element.equals(selected)) {
            select(element, cell != null ? cell.item() : title != null ? title.group() : null);
        }
        return layoutNow().groupsAt(x, y);
    }

    /// @param menu shows the context menu at a point of the panel
    void installMenu(@NotNull Consumer<Point> menu) {
        addMouseListener(new PopupHandler() {
            @Override
            public void invokePopup(Component component, int x, int y) {
                menu.accept(new Point(x, y));
            }
        });
    }

    /// @return where the context menu of the keyboard opens: on the element or the group selected
    @NotNull Point menuPoint() {
        final MapElement element = selected;
        final MapLayout.Cell cell = element == null ? null : layoutNow().cellOf(element);
        if (cell != null) {
            return new Point((int) (cell.x() + cell.width() / 2), (int) (cell.y() + cell.height() / 2));
        }
        final MapNode focus = navigation.focus();
        final MapLayout.Rect rect = focus == null ? null : layoutNow().rectOf(focus);
        return rect == null ? new Point(getWidth() / 2, getHeight() / 2)
                : new Point((int) rect.centerX(), (int) rect.y() + titleHeight() / 2);
    }

    /// @return the element selected, with the mouse or the keyboard
    @Nullable MapElement selected() {
        return selected;
    }

    /// @return what the details below the map are of: the element selected, or the group the keyboard is on
    @Nullable MapNode current() {
        final MapElement element = selected;
        if (element == null) {
            return navigation.focus();
        }
        final MapLayout.Cell cell = layoutNow().cellOf(element);
        return cell != null ? cell.item() : navigation.view().allItems().stream()
                .filter(item -> item.element().equals(element)).findFirst().orElse(null);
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

    @NotNull MapNavigation navigation() {
        return navigation;
    }

    boolean canZoomOut() {
        return navigation.isZoomed();
    }

    /// Calls the listener when the group shown changes, or its colors
    void addViewListener(@NotNull Runnable listener) {
        viewListeners.add(listener);
    }

    /// Calls the listener when another element or group is selected
    void addSelectionListener(@NotNull Runnable listener) {
        selectionListeners.add(listener);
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

    /// Enter: into the package or file the keyboard is on, or the code of the element selected in the editor, and a
    /// warning when that is no longer there
    void enter() {
        if (navigation.zoomIn()) {
            zoomed();
        } else if (selected != null && !elementActions.open().test(selected)) {
            sayMissing(menuPoint(), "ui.code.missing");
        }
    }

    /// Shift+Enter and Show in Table: the element selected, in the results table
    void selectInResultsTable() {
        if (selected != null && !elementActions.showInTable().test(selected)) {
            sayMissing(menuPoint(), "charts.navigate.missing");
        }
    }

    /// Escape: out of the group shown, which has the keyboard then
    ///
    /// @return false when the whole map is shown
    boolean zoomOut() {
        if (!navigation.zoomOut()) {
            return false;
        }
        zoomed();
        return true;
    }

    /// A click on the breadcrumb: out to a group that the one shown is in
    void zoomOutTo(@NotNull MapGroup group) {
        if (navigation.zoomOutTo(group)) {
            zoomed();
        }
    }

    boolean zoomTo(@NotNull MapGroup group) {
        if (!navigation.zoomTo(group)) {
            return false;
        }
        zoomed();
        return true;
    }

    private void focusChanged() {
        syncSelection();
        selectionChanged();
        final MapNode focus = navigation.focus();
        if (focus != null && isFocusShown()) {
            announce(MapTexts.spoken(coloring, focus));
        }
    }

    // Into a group, or out of one: where the map is now, and what the keyboard is on in it
    private void zoomed() {
        syncSelection();
        viewChanged();
        final MapNode focus = navigation.focus();
        if (focus != null && isFocusShown()) {
            announce(MapTexts.spoken(coloring, navigation.path(), focus));
        }
    }

    // A drawing with a name: macOS leaves a panel out of what a screen reader finds
    @Override
    public AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) {
            accessibleContext = new AccessibleJPanel() {
                @Override
                public AccessibleRole getAccessibleRole() {
                    return AccessibleRole.CANVAS;
                }
            };
        }
        return accessibleContext;
    }

    /// Has a screen reader say something, at once: what it was saying is of where the keyboard was. A test overrides it.
    void announce(@NotNull @Nls String text) {
        AccessibleAnnouncerUtil.announce(this, text, true);
    }

    // The platform gives the data of a component again without asking for it until something happens in the IDE, which
    // a selection is only if it is told: the menu that a right click opens on an element would act on the one before
    private void selectionChanged() {
        ActivityTracker.getInstance().inc();
        describe();
        repaint();
        selectionListeners.forEach(Runnable::run);
    }

    private void viewChanged() {
        describe();
        repaint();
        viewListeners.forEach(Runnable::run);
    }

    // The element the keyboard is on is the selected one; on a group, none is
    private void syncSelection() {
        selected = navigation.focus() instanceof MapItem item ? item.element() : null;
    }

    // What a screen reader says of the map: the node the keyboard is on, or the map
    private void describe() {
        final MapNode focus = navigation.focus();
        getAccessibleContext().setAccessibleName(MapTexts.accessibleName(coloring));
        getAccessibleContext().setAccessibleDescription(focus == null
                ? MapTexts.accessibleDescription(coloring, navigation.view())
                : MapTexts.focusDescription(coloring, focus));
    }

    /// Says an element is no longer where it was asked for. A test overrides it.
    ///
    /// @param key the text of the bundle
    void sayMissing(@NotNull Point at, @NotNull @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String key) {
        if (isShowing()) {
            WarningBalloon.show(new RelativePoint(this, at), MetroBundle.message(key));
        }
    }

    /// @return whether the ring of the focus is drawn, and its moves told to a screen reader: when the panel has the
    ///         focus of the keyboard
    boolean isFocusShown() {
        return hasFocus();
    }

    @Override
    protected void paintComponent(Graphics g) {
        g.setColor(UIUtil.getPanelBackground());
        g.fillRect(0, 0, getWidth(), getHeight());
        GraphicsUtil.setupAntialiasing(g);
        new Painter(g).paint(layoutNow().root());
        if (hovered != null) {
            paintRing(g, new MapLayout.Rect(hovered.x(), hovered.y(), hovered.width(), hovered.height()), 1);
        }
        final MapLayout.Cell cell = selected == null ? null : layoutNow().cellOf(selected);
        if (cell != null) {
            paintRing(g, new MapLayout.Rect(cell.x(), cell.y(), cell.width(), cell.height()), RING);
        }
        final MapNode focus = navigation.focus();
        final MapLayout.Rect rect = focus == null || !isFocusShown() ? null : layoutNow().rectOf(focus);
        if (rect != null) {
            paintFocus(g, rect);
        }
    }

    private static void paintRing(Graphics g, MapLayout.Rect rect, int thickness) {
        g.setColor(UIUtil.getLabelForeground());
        paintRing(g, rect, 0, thickness);
    }

    // A ring of two rings, the color of the text and the one of the background, one of which is seen on any fill
    private static void paintFocus(Graphics g, MapLayout.Rect rect) {
        g.setColor(UIUtil.getLabelForeground());
        paintRing(g, rect, 0, RING);
        g.setColor(UIUtil.getPanelBackground());
        paintRing(g, rect, RING, 2 * RING);
    }

    private static void paintRing(Graphics g, MapLayout.Rect rect, int from, int to) {
        final int x = (int) Math.round(rect.x());
        final int y = (int) Math.round(rect.y());
        final int width = (int) Math.round(rect.x() + rect.width()) - x;
        final int height = (int) Math.round(rect.y() + rect.height()) - y;
        for (int inset = from; inset < to; inset++) {
            g.drawRect(x + inset, y + inset, Math.max(0, width - 1 - 2 * inset), Math.max(0, height - 1 - 2 * inset));
        }
    }

    /// Paints the boxes and cells that meet the clip, with the colors resolved once
    private final class Painter {
        private final Graphics g;
        private final Color[] colors;
        private final Color[] outlines;
        private final Color[] texts;
        private final Rectangle clip;
        private final FontMetrics titleMetrics;
        private final Font labelFont = labelFont();
        private final FontMetrics labelMetrics;
        private final int margin = JBUI.scale(MARGIN);
        private final int titleHeight = titleHeight();

        Painter(Graphics g) {
            this.g = g;
            final MapFill[] fills = MapFill.values();
            colors = new Color[fills.length];
            outlines = new Color[fills.length];
            texts = new Color[fills.length];
            for (MapFill fill : fills) {
                colors[fill.ordinal()] = MapPalette.color(fill);
                outlines[fill.ordinal()] = MapPalette.outline(fill);
                texts[fill.ordinal()] = MapPalette.textOn(colors[fill.ordinal()]);
            }
            clip = Objects.requireNonNullElseGet(g.getClipBounds(), () -> new Rectangle(0, 0, getWidth(), getHeight()));
            titleMetrics = g.getFontMetrics(getFont());
            labelMetrics = g.getFontMetrics(labelFont);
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
            g.setColor(UIUtil.getLabelForeground());
            g.setFont(getFont());
            g.drawString(titleOf(coloring, box.group(), width - 2 * margin, titleMetrics), x + margin,
                    y + (titleHeight - titleMetrics.getHeight()) / 2 + titleMetrics.getAscent());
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
            final MapFill fill = coloring.fillOf(cell.item().element());
            g.setColor(colors[fill.ordinal()]);
            g.fillRect(x, y, width, height);
            if (outlines[fill.ordinal()] != null) {
                g.setColor(outlines[fill.ordinal()]);
                g.drawRect(x, y, width - 1, height - 1);
            }
            g.setColor(texts[fill.ordinal()]);
            g.setFont(labelFont);
            int baseline = y + margin + labelMetrics.getAscent();
            for (String line : labelOf(coloring, cell.item(), width, height, labelMetrics)) {
                g.drawString(line, x + margin, baseline);
                baseline += labelMetrics.getHeight();
            }
            final Polygon mark = MapMark.of(fill, x, y, width, height);
            if (mark != null) {
                g.fillPolygon(mark);
            }
        }

        private boolean meetsClip(double x, double y, double width, double height) {
            return x < clip.x + clip.width && x + width > clip.x && y < clip.y + clip.height && y + height > clip.y;
        }
    }

    /// @return the font of the labels, smaller than that of the titles: more names are whole, and the packages stand out
    static @NotNull Font labelFont() {
        return JBFont.small();
    }

    /// @param width what the rectangle is drawn with, as the height
    /// @return the lines of the label of a rectangle, none when it is too small for one
    static @NotNull List<String> labelOf(@NotNull MapColoring coloring, @NotNull MapItem item, int width, int height,
                                         @NotNull FontMetrics metrics) {
        final int margin = JBUI.scale(MARGIN);
        if (width < JBUI.scale(MIN_LABEL_WIDTH) || height < metrics.getHeight() + 2 * margin) {
            return List.of();
        }
        final int room = width - 2 * margin;
        return new MapLabel(room - MapMark.widthOf(coloring.fillOf(item.element()), width, height), room,
                metrics::stringWidth).lines(item.shortName(), coloring.value().apply(item.element()),
                (height - 2 * margin) / metrics.getHeight());
    }

    /// @return the title of a group as it fits in a width: the start of the name of a file, and the end of that of a
    ///         package
    static @NotNull String titleOf(@NotNull MapColoring coloring, @NotNull MapGroup group, int width,
                                   @NotNull FontMetrics metrics) {
        final String title = MapTexts.groupTitle(group);
        final boolean file = coloring.byFile() && group.groups().isEmpty();
        return file ? MapLabel.fileTitle(title, width, metrics::stringWidth)
                : MapLabel.packageTitle(title, width, metrics::stringWidth);
    }
}
