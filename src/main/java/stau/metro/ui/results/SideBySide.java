package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.Dimension;
import java.awt.Insets;

/// The counts of the Summary and its filters: in one line when there is room for both, which leaves another row for the
/// hot spots, and one under the other when there is not.
final class SideBySide extends JPanel {

    private final WrappingRow first;
    private final WrappingRow second;

    SideBySide(@NotNull WrappingRow first, @NotNull WrappingRow second) {
        super(null);
        this.first = first;
        this.second = second;
        add(first);
        add(second);
    }

    /// @return in how many rows all of it goes; one while it has no width yet
    int countRows() {
        final int width = getWidth();
        return width <= 0 || isOneLine(width) ? 1 : countRows(first, width) + countRows(second, width);
    }

    private static int countRows(WrappingRow row, int width) {
        return row.isVisible() ? row.countRows(width) : 0;
    }

    private boolean isOneLine(int width) {
        return first.isVisible() && second.isVisible() && first.unwrappedWidth() + second.unwrappedWidth() <= width;
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(second.getPreferredSize().width, layOut(getWidth(), false));
    }

    @Override
    public Dimension getMinimumSize() {
        return getPreferredSize();
    }

    @Override
    public void doLayout() {
        layOut(getWidth(), true);
    }

    // As in WrappingRow, the height follows the width from the next layout
    @Override
    public void setBounds(int x, int y, int width, int height) {
        final boolean otherWidth = width != getWidth();
        super.setBounds(x, y, width, height);
        if (otherWidth) {
            SwingUtilities.invokeLater(this::revalidate);
        }
    }

    // The height of both, and their places if they are to be given
    private int layOut(int width, boolean place) {
        if (width > 0 && isOneLine(width)) {
            return layOutInOneLine(width, place);
        }
        final int height = first.isVisible() ? first.heightAt(width) : 0;
        final int secondHeight = second.isVisible() ? second.heightAt(width) : 0;
        if (place) {
            first.setBounds(0, 0, width, height);
            second.setBounds(0, height, width, secondHeight);
        }
        return height + secondHeight;
    }

    // The texts of both at the same height, whatever their borders are
    private int layOutInOneLine(int width, boolean place) {
        final int firstWidth = first.unwrappedWidth();
        final int height = first.heightAt(firstWidth);
        final int secondHeight = second.heightAt(width - firstWidth);
        final int lower = middleOf(second, secondHeight) - middleOf(first, height);
        final int y = Math.max(0, lower);
        final int secondY = Math.max(0, -lower);
        if (place) {
            first.setBounds(0, y, firstWidth, height);
            second.setBounds(firstWidth, secondY, width - firstWidth, secondHeight);
        }
        return Math.max(y + height, secondY + secondHeight);
    }

    private static int middleOf(WrappingRow row, int height) {
        final Insets insets = row.getInsets();
        return insets.top + (height - insets.top - insets.bottom) / 2;
    }
}
