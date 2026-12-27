package stau.metro.ui.results;

import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;

/// Components side by side, as those above the hot spots of the Summary. What does not fit goes to a row below, instead
/// of being cut, and every row is whole.
///
/// The height follows the width from the layout after the one that changed it, as in the notices of the Summary.
final class WrappingRow extends JPanel {

    private static final int FIELD_MIN = 120;
    private static final int FIELD_MAX = 240;
    private static final int GAP = 12;
    // The rows below the one of the field start where its box does, which is inside its bounds
    private static final int INDENT = 4;

    private @Nullable Component field = null;
    private @Nullable Component atEnd = null;
    private @Nullable Component filling = null;
    private List<Component> together = List.of();

    WrappingRow() {
        super(null);
    }

    /// Adds a field, which takes the width that the others leave in its row, up to a limit.
    void addField(@NotNull Component component) {
        field = component;
        add(component);
    }

    /// Adds components that go together to the row below when they do not all fit beside the ones before. Only when that
    /// row has no room for all of them either, they go on in another one.
    void addTogether(@NotNull List<? extends Component> components) {
        together = List.copyOf(components);
        together.forEach(this::add);
    }

    /// Adds the last component, which is at the right of its row. Alone in it, it is at the left, where the eye is.
    void addAtEnd(@NotNull Component component) {
        atEnd = component;
        add(component);
    }

    /// Adds the last component, which takes the width that its row has left. It never has a row of its own: without
    /// room for it, it is not there.
    void addFilling(@NotNull Component component) {
        filling = component;
        add(component);
    }

    /// @return in how many rows what is visible goes; all in one while it has no width yet
    int countRows() {
        return countRows(getWidth());
    }

    int countRows(int width) {
        return rows(width).size();
    }

    /// The width that it needs for all of it in one row.
    int unwrappedWidth() {
        final Insets insets = getInsets();
        return insets.left + widthOf(List.of(getComponents())) + insets.right;
    }

    /// The height of its rows at a width.
    int heightAt(int width) {
        return layOut(width, false);
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(JBUI.scale(FIELD_MIN), layOut(getWidth(), false));
    }

    @Override
    public Dimension getMinimumSize() {
        return getPreferredSize();
    }

    @Override
    public void doLayout() {
        layOut(getWidth(), true);
    }

    @Override
    public void setBounds(int x, int y, int width, int height) {
        final boolean otherWidth = width != getWidth();
        super.setBounds(x, y, width, height);
        if (otherWidth) {
            SwingUtilities.invokeLater(this::revalidate);
        }
    }

    // The width that a component needs at least
    private int widthOf(Component component) {
        return component == field ? JBUI.scale(FIELD_MIN) : component.getPreferredSize().width;
    }

    // The width that the visible ones need side by side
    private int widthOf(List<Component> components) {
        final List<Component> visible = components.stream().filter(Component::isVisible).toList();
        return visible.stream().mapToInt(this::widthOf).sum() + JBUI.scale(GAP) * Math.max(0, visible.size() - 1);
    }

    // The height of the rows, and the place of each component if it is to be given
    private int layOut(int width, boolean place) {
        final Insets insets = getInsets();
        final int available = availableIn(width);
        int y = insets.top;
        if (place && filling != null) {
            filling.setBounds(0, 0, 0, 0);
        }
        for (List<Component> line : rows(width)) {
            final int indent = y > insets.top ? indentBelow() : 0;
            y += (y > insets.top ? JBUI.scale(2) : 0);
            y += placeLine(line, insets.left + indent, y, available - indent, place);
        }
        return y + insets.bottom;
    }

    private int indentBelow() {
        return field == null ? 0 : JBUI.scale(INDENT);
    }

    private int availableIn(int width) {
        final Insets insets = getInsets();
        return width <= 0 ? Integer.MAX_VALUE : width - insets.left - insets.right;
    }

    // The visible components of each row; one without any when nothing is visible
    private List<List<Component>> rows(int width) {
        final int available = availableIn(width);
        final Component firstTogether = together.stream().filter(Component::isVisible).findFirst().orElse(null);
        final List<List<Component>> rows = new ArrayList<>();
        List<Component> line = new ArrayList<>();
        rows.add(line);
        for (Component component : getComponents()) {
            if (!component.isVisible()) {
                continue;
            }
            final int needed = component == firstTogether ? widthOf(together) : widthOf(component);
            final int indent = rows.size() > 1 ? indentBelow() : 0;
            if (!line.isEmpty() && widthOf(line) + JBUI.scale(GAP) + needed > available - indent) {
                if (component == filling) {
                    continue;
                }
                line = new ArrayList<>();
                rows.add(line);
            }
            line.add(component);
        }
        return rows;
    }

    private int placeLine(List<Component> line, int left, int y, int available, boolean place) {
        final int height = line.stream().mapToInt(component -> component.getPreferredSize().height).max().orElse(0);
        if (!place) {
            return height;
        }
        int spare = Math.max(0, available - widthOf(line));
        int x = left;
        for (Component component : line) {
            final Dimension size = component.getPreferredSize();
            int componentWidth = Math.min(size.width, available);
            if (component == field) {
                final int extra = Math.min(spare, JBUI.scale(FIELD_MAX - FIELD_MIN));
                componentWidth = Math.min(available, JBUI.scale(FIELD_MIN) + extra);
                spare -= extra;
            } else if (component == atEnd && line.size() > 1) {
                x += spare;
            } else if (component == filling) {
                componentWidth += spare;
            }
            component.setBounds(x, y + (height - size.height) / 2, componentWidth, size.height);
            x += componentWidth + JBUI.scale(GAP);
        }
        return height;
    }
}
