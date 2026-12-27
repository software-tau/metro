package stau.metro.ui.map;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.treemap.Treemap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/// The rectangles of a map for one size: each group laid out by its lines inside its parent, each item inside
/// its group. A group other than the root has a title strip when it is tall and wide enough for it to say something and to
/// leave the most of the group to its items.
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
    private final Map<MapElement, Cell> cells = new HashMap<>();
    private final Map<MapItem, Cell> itemCells = new IdentityHashMap<>();
    private final Map<MapGroup, Box> groupBoxes = new IdentityHashMap<>();

    /// The place of a node of the map
    record Rect(double x, double y, double width, double height) {

        double centerX() {
            return x + width / 2;
        }

        double centerY() {
            return y + height / 2;
        }
    }

    /// Free at the right of a group and below it, beside the line between its items and the next ones, so that the
    /// groups are told apart. A small group keeps all of its place.
    static final double GROUP_GAP = 2;
    private static final double GAP_FROM = 40;
    // The least width of a group with a title, in heights of the title: some six characters
    private static final double MIN_TITLED_WIDTH = 2.5;

    private MapLayout(@NotNull MapGroup root, double width, double height, double titleHeight) {
        this.titleHeight = titleHeight;
        this.root = box(root, 0, 0, width, height, false);
    }

    static @NotNull MapLayout of(@NotNull MapGroup root, double width, double height, double titleHeight) {
        return new MapLayout(root, width, height, titleHeight);
    }

    private Box box(MapGroup group, double x, double y, double width, double height, boolean canHaveTitle) {
        final boolean titled = canHaveTitle && height > 2 * titleHeight && width >= MIN_TITLED_WIDTH * titleHeight;
        final double top = titled ? y + titleHeight : y;
        final double inner = titled ? height - titleHeight : height;
        final List<Box> boxes = new ArrayList<>(group.groups().size());
        final List<Cell> boxCells = new ArrayList<>(group.items().size());
        final Treemap.Rect inside = new Treemap.Rect(x, top, width, inner);
        if (!group.groups().isEmpty()) {
            final List<Treemap.Rect> places = Treemap.layout(
                    group.groups().stream().mapToDouble(MapGroup::lines).toArray(), inside);
            for (int i = 0; i < places.size(); i++) {
                final Treemap.Rect place = places.get(i);
                if (place.hasArea()) {
                    boxes.add(box(group.groups().get(i), place.x(), place.y(),
                            withGap(place.x(), place.width(), x + width),
                            withGap(place.y(), place.height(), top + inner), true));
                }
            }
        } else {
            final List<Treemap.Rect> places = Treemap.layout(
                    group.items().stream().mapToDouble(MapItem::lines).toArray(), inside);
            for (int i = 0; i < places.size(); i++) {
                final Treemap.Rect place = places.get(i);
                if (place.hasArea()) {
                    final MapItem item = group.items().get(i);
                    final Cell cell = new Cell(item, place.x(), place.y(), place.width(), place.height());
                    boxCells.add(cell);
                    cells.put(item.element(), cell);
                    itemCells.put(item, cell);
                }
            }
        }
        final Box box = new Box(group, x, y, width, height, titled, List.copyOf(boxes), List.copyOf(boxCells));
        groupBoxes.put(group, box);
        return box;
    }

    /// @return the length of a group without the gap that follows it, which there is not at the end of the parent
    private static double withGap(double start, double length, double end) {
        return length < GAP_FROM || start + length > end - 1 ? length : length - GROUP_GAP;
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

    /// @return the groups at the point, from the outer to the inner one, without the one the map shows
    @NotNull List<MapGroup> groupsAt(double x, double y) {
        final List<MapGroup> groups = new ArrayList<>();
        Box box = root;
        while (box != null) {
            Box inside = null;
            for (Box child : box.boxes()) {
                if (child.contains(x, y)) {
                    inside = child;
                    groups.add(child.group());
                    break;
                }
            }
            box = inside;
        }
        return groups;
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

    /// @return the cell of the element, null when it has none in this layout
    @Nullable Cell cellOf(@NotNull MapElement element) {
        return cells.get(element);
    }
}
