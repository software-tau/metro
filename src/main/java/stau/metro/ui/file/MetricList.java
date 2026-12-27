package stau.metro.ui.file;

import com.intellij.ui.CollectionListModel;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.breakdown.MetricBreakdown;
import stau.metro.editor.LiveValue;
import stau.metro.i18n.MetroBundle;
import stau.metro.thresholds.Severity;
import stau.metro.ui.LiteralText;

import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseEvent;
import java.awt.font.TextAttribute;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/// The metrics of an element of the current file, one under another: its name, its value, the value against its thresholds
/// ([ThresholdBar]) and the threshold to look at. The columns are as wide as their longest text. Without room for them the
/// bar goes on a second line. In My Changes the value goes with the one before.
///
/// The value is a link to what adds up to it, where its metric is told in parts, as the one of a hint in the editor. The
/// name opens the help of the metric, and only looks as a link under the mouse: with all the names in blue it would not be
/// seen which values have something behind.
final class MetricList extends JBList<LiveValue> {

    private static final int ICON = 16;
    private static final int GAP = 10;
    private static final int MARGIN = 8;
    private static final int MINIMUM_BAR = 60;
    private static final int MAXIMUM_BAR = 220;

    /// What a click opens.
    enum Link {
        /// the help of the metric
        NAME,
        /// what adds up to the value
        VALUE
    }

    private record Target(int row, @NotNull Link link) {
    }

    private final CollectionListModel<LiveValue> model = new CollectionListModel<>();
    private final Function<LiveValue, String> beforeOf;
    // the widths of the texts of the rows, in pixels
    private int nameWidth = 0;
    private int valueWidth = 0;
    private int limitWidth = 0;
    private boolean twoLines = false;
    private @Nullable Target underMouse = null;

    MetricList() {
        this(value -> "");
    }

    /// @param beforeOf what goes before a value, or an empty text
    MetricList(@NotNull Function<LiveValue, String> beforeOf) {
        this.beforeOf = beforeOf;
        setModel(model);
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setCellRenderer(new Renderer());
        getAccessibleContext().setAccessibleName(MetroBundle.message("file.metrics"));
        getAccessibleContext().setAccessibleDescription(MetroBundle.message("file.metrics.keys"));
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                fitWidth();
            }
        });
    }

    /// Shows the values of an element; the metric selected stays if the element has it.
    void show(@NotNull List<LiveValue> values) {
        final LiveValue before = getSelectedValue();
        nameWidth = widest(values, value -> width(value.metric().getDisplayName()));
        valueWidth = widest(values, value -> widthBefore(value) + width(value.shown()));
        limitWidth = widest(values, value -> width(FileTexts.limit(value)));
        underMouse = null;
        model.replaceAll(values);
        for (int i = 0; before != null && i < values.size(); i++) {
            if (values.get(i).metric().equals(before.metric())) {
                setSelectedIndex(i);
            }
        }
        fitWidth();
    }

    private static int widest(List<LiveValue> values, ToIntFunction<LiveValue> width) {
        return values.stream().mapToInt(width).max().orElse(0);
    }

    private int width(String text) {
        return getFontMetrics(getFont()).stringWidth(text) + JBUI.scale(2);
    }

    // With the space that parts it from the value
    private int widthBefore(LiveValue value) {
        final String before = beforeOf.apply(value);
        return before.isEmpty() ? 0 : width(before + ' ');
    }

    /// The link of a row that is at the point, or `null`.
    @Nullable Link linkAt(@NotNull Point point) {
        final Target target = targetAt(point);
        return target == null ? null : target.link();
    }

    private @Nullable Target targetAt(Point point) {
        final int index = indexAt(point);
        if (index < 0) {
            return null;
        }
        final Rectangle cell = getCellBounds(index, index);
        final LiveValue value = model.getElementAt(index);
        final Places places = places(cell.width, cell.height, value);
        final Point inCell = new Point(point.x - cell.x, point.y - cell.y);
        if (isToldInParts(value) && easyToHit(places.value()).contains(inCell)) {
            return new Target(index, Link.VALUE);
        }
        final Rectangle name = places.name();
        name.width = Math.min(name.width, width(value.metric().getDisplayName()));
        return name.contains(inCell) ? new Target(index, Link.NAME) : null;
    }

    // A value may be of one digit
    private static Rectangle easyToHit(Rectangle value) {
        final int around = JBUI.scale(GAP) / 2;
        return new Rectangle(value.x - around, value.y, value.width + 2 * around, value.height);
    }

    /// Whether the metric of the value is told in parts, and there are some.
    static boolean isToldInParts(@NotNull LiveValue value) {
        return MetricBreakdown.supports(value.metric()) && value.value() > 0;
    }

    int indexAt(@NotNull Point point) {
        final int index = locationToIndex(point);
        return index >= 0 && getCellBounds(index, index).contains(point) ? index : -1;
    }

    // The platform asks for the cursor of the component when the mouse moves over it
    @Override
    protected void processMouseMotionEvent(MouseEvent event) {
        super.processMouseMotionEvent(event);
        if (event.getID() == MouseEvent.MOUSE_MOVED) {
            putUnderMouse(targetAt(event.getPoint()));
        }
    }

    @Override
    protected void processMouseEvent(MouseEvent event) {
        super.processMouseEvent(event);
        if (event.getID() == MouseEvent.MOUSE_EXITED) {
            putUnderMouse(null);
        }
    }

    private void putUnderMouse(@Nullable Target target) {
        setCursor(target == null ? null : Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        if (target == null ? underMouse != null : !target.equals(underMouse)) {
            underMouse = target;
            repaint();
        }
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        final int index = indexAt(event.getPoint());
        if (index < 0) {
            return null;
        }
        final LiveValue value = model.getElementAt(index);
        final List<String> lines = new ArrayList<>(List.of(FileTexts.sentence(value)));
        if (value.summary() != null) {
            lines.add(value.summary());
        }
        lines.add(MetroBundle.message(isToldInParts(value) ? "file.metrics.click.value" : "file.metrics.click.name"));
        return LiteralText.html(lines);
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    // The list keeps the heights of its rows until it is told that they change
    private void fitWidth() {
        final int oneLine = JBUI.scale(MARGIN + ICON + GAP) + nameWidth + JBUI.scale(GAP) + valueWidth
                + JBUI.scale(GAP + MINIMUM_BAR + GAP) + limitWidth + JBUI.scale(MARGIN);
        final boolean narrow = getWidth() > 0 && getWidth() < oneLine && limitWidth > 0;
        if (narrow != twoLines) {
            twoLines = narrow;
            setCellRenderer(new Renderer());
        }
    }

    private record Columns(int name, int value, int bar, int limit) {
    }

    // On one line the bar takes what the texts leave, up to a width; on two, the value goes to the right end of the
    // first one, and the bar takes what the threshold leaves in the second
    private Columns columns(int width) {
        final int room = width - JBUI.scale(MARGIN + ICON + GAP + MARGIN);
        if (twoLines) {
            return new Columns(Math.max(0, room - valueWidth - JBUI.scale(GAP)), valueWidth,
                    Math.max(0, room - limitWidth - JBUI.scale(GAP)), limitWidth);
        }
        final int bar = Math.clamp(room - nameWidth - valueWidth - limitWidth - 3L * JBUI.scale(GAP), 0,
                limitWidth == 0 ? 0 : JBUI.scale(MAXIMUM_BAR));
        return new Columns(Math.min(nameWidth, Math.max(0, room - valueWidth - JBUI.scale(GAP))), valueWidth, bar,
                limitWidth);
    }

    /// Where the parts of a row go in it.
    private record Places(Rectangle severity, Rectangle name, Rectangle before, Rectangle value, Rectangle bar,
                          Rectangle limit) {
    }

    private Places places(int width, int height, LiveValue shown) {
        final Columns columns = columns(width);
        final int gap = JBUI.scale(GAP);
        final int left = JBUI.scale(MARGIN);
        final int top = JBUI.scale(3);
        final int line = twoLines ? (height - 2 * top) / 2 : height - 2 * top;
        final int start = left + JBUI.scale(ICON) + gap;
        final int valueStart = start + columns.name() + gap;
        // the value ends its column, and what goes before is beside it
        final int own = Math.min(columns.value(), width(shown.shown()));
        final int before = Math.min(columns.value() - own, widthBefore(shown));
        final int ownStart = valueStart + columns.value() - own;
        final int second = twoLines ? top + line : top;
        final int barStart = twoLines ? start : valueStart + columns.value() + gap;
        return new Places(new Rectangle(left, top, JBUI.scale(ICON), line),
                new Rectangle(start, top, columns.name(), line),
                new Rectangle(ownStart - before, top, before, line),
                new Rectangle(ownStart, top, own, line),
                new Rectangle(barStart, second, columns.bar(), line),
                new Rectangle(barStart + columns.bar() + gap, second, columns.limit(), line));
    }

    private final class Renderer extends JPanel implements ListCellRenderer<LiveValue> {

        private final JBLabel severity = new JBLabel();
        private final JBLabel name = new JBLabel();
        private final JBLabel before = new JBLabel();
        private final JBLabel value = new JBLabel("", JBLabel.RIGHT);
        private final ThresholdBar bar = new ThresholdBar();
        private final JBLabel limit = new JBLabel();
        private @Nullable LiveValue shown = null;

        Renderer() {
            super(null);
            for (final JComponent part : List.of(severity, name, before, value, bar, limit)) {
                add(part);
            }
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends LiveValue> list, LiveValue shown, int index,
                                                      boolean selected, boolean focused) {
            this.shown = shown;
            final boolean active = list.hasFocus();
            final Color text = UIUtil.getListForeground(selected, active);
            setBackground(selected ? UIUtil.getListSelectionBackground(active) : list.getBackground());
            severity.setIcon(ElementList.iconOf(shown.accepted() ? Severity.OK : shown.assessment().severity()));
            name.setText(shown.metric().getDisplayName());
            name.setForeground(text);
            name.setFont(font(list, isUnderMouse(index, Link.NAME)));
            before.setText(beforeOf.apply(shown));
            before.setForeground(ElementRow.quiet(list, selected));
            value.setText(shown.shown());
            // on the selection of the list that has the focus the color of the links is not read well in every theme
            final boolean link = isToldInParts(shown);
            final boolean plain = selected && active;
            value.setForeground(link && !plain ? JBUI.CurrentTheme.Link.Foreground.ENABLED : text);
            value.setFont(font(list, link && (plain || isUnderMouse(index, Link.VALUE))));
            bar.setBackground(getBackground());
            bar.show(shown);
            limit.setText(FileTexts.limit(shown));
            limit.setForeground(ElementRow.quiet(list, selected));
            getAccessibleContext().setAccessibleName(FileTexts.sentence(shown));
            return this;
        }

        private boolean isUnderMouse(int index, Link link) {
            return underMouse != null && underMouse.row() == index && underMouse.link() == link;
        }

        private Font font(JList<?> list, boolean underlined) {
            return underlined ? list.getFont().deriveFont(Map.of(TextAttribute.UNDERLINE, TextAttribute.UNDERLINE_ON))
                    : list.getFont();
        }

        @Override
        public Dimension getPreferredSize() {
            final int line = name.getPreferredSize().height;
            return new Dimension(0, JBUI.scale(6) + (twoLines ? 2 * line : Math.max(line, JBUI.scale(ICON))));
        }

        @Override
        public void doLayout() {
            if (shown == null) {
                return;
            }
            final Places places = places(getWidth(), getHeight(), shown);
            severity.setBounds(places.severity());
            name.setBounds(places.name());
            before.setBounds(places.before());
            value.setBounds(places.value());
            bar.setBounds(places.bar());
            limit.setBounds(places.limit());
        }
    }
}
