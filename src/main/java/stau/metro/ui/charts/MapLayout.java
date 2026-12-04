package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/// The rectangles of a map for one size: each group laid out by its lines inside its parent, each item inside
/// its group. A group other than the root has a title strip when it is tall and wide enough.
final class MapLayout {

    record Cell(@NotNull MapItem item, double x, double y, double width, double height) {

        boolean contains(double px, double py) {
            return px >= x && px < x + width && py >= y && py < y + height;
        }
    }

    /// @param titled whether the top `titleHeight` of the box is the strip with the name of the group
    record Box(@NotNull MapGroup group, double x, double y, double width, double height, boolean titled,
               @NotNull List<Box> boxes, @NotNull List<Cell> cells) {

        boolean contains(double px, double py) {
            return px >= x && px < x + width && py >= y && py < y + height;
        }
    }

    private final Box root;
    private final double titleHeight;
    private final Map<String, Cell> cells = new HashMap<>();
    private final Map<MapItem, Cell> itemCells = new IdentityHashMap<>();
    private final Map<MapGroup, Box> groupBoxes = new IdentityHashMap<>();

    /// The place of a node of the map
    record Rect(double x, double y, double width, double height) {

        double centreX() {
            return x + width / 2;
        }

        double centreY() {
            return y + height / 2;
        }
    }

    private MapLayout(@NotNull MapGroup root, double width, double height, double titleHeight) {
        this.titleHeight = titleHeight;
        this.root = box(root, 0, 0, width, height, false);
    }

    static @NotNull MapLayout of(@NotNull MapGroup root, double width, double height, double titleHeight) {
        return new MapLayout(root, width, height, titleHeight);
    }

    private Box box(MapGroup group, double x, double y, double width, double height, boolean canHaveTitle) {
        final boolean titled = canHaveTitle && height >= 3 * titleHeight && width >= 4 * titleHeight;
        final double top = titled ? y + titleHeight : y;
        final double inner = titled ? height - titleHeight : height;
        final List<Box> boxes = new ArrayList<>(group.groups().size());
        final List<Cell> boxCells = new ArrayList<>(group.items().size());
        if (!group.groups().isEmpty()) {
            final double[] weights = new double[group.groups().size()];
            for (int i = 0; i < weights.length; i++) {
                weights[i] = group.groups().get(i).lines();
            }
            final double[] rects = Squarify.layout(weights, x, top, width, inner);
            for (int i = 0; i < weights.length; i++) {
                if (hasArea(rects, i)) {
                    boxes.add(box(group.groups().get(i), rects[4 * i], rects[4 * i + 1], rects[4 * i + 2],
                            rects[4 * i + 3], true));
                }
            }
        } else {
            final double[] weights = new double[group.items().size()];
            for (int i = 0; i < weights.length; i++) {
                weights[i] = group.items().get(i).lines();
            }
            final double[] rects = Squarify.layout(weights, x, top, width, inner);
            for (int i = 0; i < weights.length; i++) {
                if (hasArea(rects, i)) {
                    final MapItem item = group.items().get(i);
                    final Cell cell = new Cell(item, rects[4 * i], rects[4 * i + 1], rects[4 * i + 2],
                            rects[4 * i + 3]);
                    boxCells.add(cell);
                    cells.put(item.element().name(), cell);
                    itemCells.put(item, cell);
                }
            }
        }
        final Box box = new Box(group, x, y, width, height, titled, List.copyOf(boxes), List.copyOf(boxCells));
        groupBoxes.put(group, box);
        return box;
    }

    private static boolean hasArea(double[] rects, int i) {
        return rects[4 * i + 2] > 0 && rects[4 * i + 3] > 0;
    }

    @NotNull Box root() {
        return root;
    }

    /// @return the cell at the point, found by going down the boxes; null on a title strip and outside the map
    @Nullable Cell cellAt(double x, double y) {
        Box box = root;
        if (!box.contains(x, y)) {
            return null;
        }
        while (true) {
            if (box.titled() && y < box.y() + titleHeight) {
                return null;
            }
            if (box.boxes().isEmpty()) {
                for (Cell cell : box.cells()) {
                    if (cell.contains(x, y)) {
                        return cell;
                    }
                }
                return null;
            }
            Box inside = null;
            for (Box child : box.boxes()) {
                if (child.contains(x, y)) {
                    inside = child;
                    break;
                }
            }
            if (inside == null) {
                return null;
            }
            box = inside;
        }
    }

    /// @return the box of the deepest group whose title strip is at the point; null elsewhere, and where a group is
    /// too small for its title
    @Nullable Box titleAt(double x, double y) {
        Box box = root;
        if (!box.contains(x, y)) {
            return null;
        }
        while (true) {
            if (box.titled() && y < box.y() + titleHeight) {
                return box;
            }
            Box inside = null;
            for (Box child : box.boxes()) {
                if (child.contains(x, y)) {
                    inside = child;
                    break;
                }
            }
            if (inside == null) {
                return null;
            }
            box = inside;
        }
    }

    /// @return where the node is, or null when its area is nothing and it has no place
    @Nullable Rect rectOf(@NotNull MapNode node) {
        if (node instanceof MapItem item) {
            final Cell cell = itemCells.get(item);
            return cell == null ? null : new Rect(cell.x(), cell.y(), cell.width(), cell.height());
        }
        final Box box = groupBoxes.get((MapGroup) node);
        return box == null ? null : new Rect(box.x(), box.y(), box.width(), box.height());
    }

    /// @return the cell of the element, by its name
    @Nullable Cell cellOf(@NotNull String element) {
        return cells.get(element);
    }
}
