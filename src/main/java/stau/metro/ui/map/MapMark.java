package stau.metro.ui.map;

import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.awt.Polygon;

/// The sign, at the top right of a rectangle of the map, of what is beyond a threshold, for who does not tell its color
/// from the others: the corner cut off for an error, and the triangle of the warnings of the HTML report for a warning.
/// The legend has the same ones.
final class MapMark {

    // The side of the corner of an error, and the least that can be seen
    private static final int CORNER = 8;
    private static final int MIN_CORNER = 3;
    // The triangle of a warning, and how far it is from the edges
    private static final int TRIANGLE_WIDTH = 6;
    private static final int TRIANGLE_HEIGHT = 5;
    private static final int INSET = 3;

    private MapMark() {
    }

    /// @return the mark of a rectangle of the fill, null when the fill has none or the rectangle has no room for it
    static @Nullable Polygon of(@NotNull MapFill fill, int x, int y, int width, int height) {
        return switch (fill) {
            case ERROR -> corner(x + width, y, Math.min(JBUI.scale(CORNER), Math.min(width, height)));
            case WARNING -> hasTriangle(width, height)
                    ? triangle(x + width - JBUI.scale(INSET), y + JBUI.scale(INSET)) : null;
            default -> null;
        };
    }

    /// @return what the mark takes of the first line of the label; nothing for a corner, which ends above it
    static int widthOf(@NotNull MapFill fill, int width, int height) {
        return fill == MapFill.WARNING && hasTriangle(width, height) ? JBUI.scale(TRIANGLE_WIDTH + INSET) : 0;
    }

    private static boolean hasTriangle(int width, int height) {
        return width >= JBUI.scale(TRIANGLE_WIDTH + 2 * INSET) && height >= JBUI.scale(TRIANGLE_HEIGHT + 2 * INSET);
    }

    private static @Nullable Polygon corner(int right, int top, int size) {
        return size < MIN_CORNER ? null
                : new Polygon(new int[]{right - size, right, right}, new int[]{top, top, top + size}, 3);
    }

    private static Polygon triangle(int right, int top) {
        // even, so that its point is in the middle
        final int half = JBUI.scale(TRIANGLE_WIDTH) / 2;
        final int bottom = top + JBUI.scale(TRIANGLE_HEIGHT);
        return new Polygon(new int[]{right - 2 * half, right, right - half}, new int[]{bottom, bottom, top}, 3);
    }
}
