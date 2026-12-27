package stau.metro.ui.map;

import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.awt.*;

/// A bar with something on the left, something on the right and, between them, what takes the width that is left, as
/// the path of the map. When the bar is too narrow for the three, the middle goes below, over the whole width: the
/// results may be in a wide window at the bottom or in a narrow one at a side.
final class BarLayout implements LayoutManager {

    private static final int GAP = 12;
    // The width of the middle under which it goes below
    private static final int MIN_FILL = 160;

    private final @Nullable Component left;
    private final @NotNull Component middle;
    private final @NotNull Component right;

    BarLayout(@Nullable Component left, @NotNull Component middle, @NotNull Component right) {
        this.left = left;
        this.middle = middle;
        this.right = right;
    }

    private static Dimension sizeOf(@Nullable Component component) {
        return component == null || !component.isVisible() ? new Dimension() : component.getPreferredSize();
    }

    private boolean isMiddleBelow(int width) {
        final int middleWidth = sizeOf(middle).width;
        return middleWidth > 0 && sizeOf(left).width + sizeOf(right).width + 2 * JBUI.scale(GAP)
                + Math.min(middleWidth, JBUI.scale(MIN_FILL)) > width;
    }

    // The width the bar will have, that of its container: its own is still the one it had when its height is asked for
    private static int widthOf(Container bar) {
        final Container parent = bar.getParent();
        final int width = parent == null || parent.getWidth() == 0 ? bar.getWidth() : parent.getWidth();
        return width == 0 ? Integer.MAX_VALUE : width;
    }

    @Override
    public Dimension preferredLayoutSize(Container bar) {
        final Insets insets = bar.getInsets();
        final Dimension leftSize = sizeOf(left);
        final Dimension middleSize = sizeOf(middle);
        final Dimension rightSize = sizeOf(right);
        final int row = Math.max(leftSize.height, rightSize.height);
        final boolean below = isMiddleBelow(widthOf(bar) - insets.left - insets.right);
        return new Dimension(leftSize.width + middleSize.width + rightSize.width + 2 * JBUI.scale(GAP)
                + insets.left + insets.right,
                (below ? row + middleSize.height : Math.max(row, middleSize.height)) + insets.top + insets.bottom);
    }

    @Override
    public Dimension minimumLayoutSize(Container bar) {
        return new Dimension(0, preferredLayoutSize(bar).height);
    }

    @Override
    public void layoutContainer(Container bar) {
        final Insets insets = bar.getInsets();
        final int width = bar.getWidth() - insets.left - insets.right;
        final int height = bar.getHeight() - insets.top - insets.bottom;
        final Dimension rightSize = sizeOf(right);
        final boolean below = isMiddleBelow(width);
        final int row = below ? Math.max(sizeOf(left).height, rightSize.height) : height;
        final int leftWidth = Math.max(0, Math.min(sizeOf(left).width, width - rightSize.width));
        place(left, insets.left, insets.top, leftWidth, row);
        final int rightWidth = Math.min(rightSize.width, width - leftWidth);
        place(right, insets.left + width - rightWidth, insets.top, rightWidth, row);
        if (below) {
            place(middle, insets.left, insets.top + row, width, height - row);
        } else {
            final int start = leftWidth == 0 ? 0 : leftWidth + JBUI.scale(GAP);
            place(middle, insets.left + start, insets.top,
                    Math.max(0, width - start - rightWidth - JBUI.scale(GAP)), row);
        }
    }

    // In the middle of its row, as high as it asks for
    private static void place(@Nullable Component component, int x, int y, int width, int rowHeight) {
        if (component != null) {
            final int height = Math.min(rowHeight, component.getPreferredSize().height);
            component.setBounds(x, y + (rowHeight - height) / 2, width, height);
        }
    }

    @Override
    public void addLayoutComponent(String name, Component component) {
        // The components are those of the constructor
    }

    @Override
    public void removeLayoutComponent(Component component) {
        // The components are those of the constructor
    }
}
