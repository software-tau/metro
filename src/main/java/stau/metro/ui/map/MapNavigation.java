package stau.metro.ui.map;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/// Where the user is in the map, without Swing: the group the map is zoomed in (the whole map to start with), and
/// the node, among what that group holds, the keyboard is on. Enter goes into a group, Escape comes out of it, and
/// the arrows move to the neighbour that is in that direction in the layout.
final class MapNavigation {

    enum Direction {
        LEFT, RIGHT, UP, DOWN
    }

    // How much a neighbour off the line of the arrow costs, in distances along it
    private static final double OFF_LINE = 2;
    private static final double EPSILON = 1e-9;

    private final MapGroup root;
    // the groups the map has been zoomed into, the whole map first; the last one is the map shown
    private final Deque<MapGroup> path = new ArrayDeque<>();
    private @Nullable MapNode focus;

    MapNavigation(@NotNull MapGroup root) {
        this.root = root;
        path.addLast(root);
    }

    /// @return the group the map shows
    @NotNull MapGroup view() {
        return path.getLast();
    }

    /// @return the groups from the whole map to the one shown
    @NotNull List<MapGroup> path() {
        return List.copyOf(path);
    }

    boolean isZoomed() {
        return path.size() > 1;
    }

    /// @return what the keyboard is on, one of {@link #children()}; null when it is on nothing yet
    @Nullable MapNode focus() {
        return focus;
    }

    /// @return what the shown group holds: its groups, or its items, largest first
    @NotNull List<MapNode> children() {
        final MapGroup view = view();
        return view.groups().isEmpty() ? List.copyOf(view.items()) : List.copyOf(view.groups());
    }

    /// Puts the keyboard on a node, or on nothing; a node that is not one of the children is ignored
    void focus(@Nullable MapNode node) {
        if (node == null || contains(children(), node)) {
            focus = node;
        }
    }

    /// Puts the keyboard on the largest child when it is on nothing
    void focusFirst() {
        if (focus == null) {
            final List<MapNode> children = children();
            focus = children.isEmpty() ? null : children.get(0);
        }
    }

    /// Puts the keyboard on the largest child, or the smallest
    void focusEnd(boolean last) {
        final List<MapNode> children = children();
        focus = children.isEmpty() ? null : children.get(last ? children.size() - 1 : 0);
    }

    /// Moves the keyboard to the neighbour in a direction: the nearest child whose center is on that side of the
    /// center of the one it is on, and not far off the line. Without anything focused, it goes to the largest child.
    ///
    /// @return whether it moved
    boolean move(@NotNull Direction direction, @NotNull MapLayout layout) {
        if (focus == null) {
            focusFirst();
            return focus != null;
        }
        final MapLayout.Rect from = layout.rectOf(focus);
        if (from == null) {
            return false;
        }
        MapNode best = null;
        double bestCost = Double.POSITIVE_INFINITY;
        for (MapNode candidate : children()) {
            final MapLayout.Rect to = candidate == focus ? null : layout.rectOf(candidate);
            if (to == null) {
                continue;
            }
            final double dx = to.centerX() - from.centerX();
            final double dy = to.centerY() - from.centerY();
            final double along = switch (direction) {
                case LEFT -> -dx;
                case RIGHT -> dx;
                case UP -> -dy;
                case DOWN -> dy;
            };
            if (along <= EPSILON) {
                continue;
            }
            final double across = Math.abs(direction == Direction.LEFT || direction == Direction.RIGHT ? dy : dx);
            final double cost = along + OFF_LINE * across;
            if (cost < bestCost) {
                bestCost = cost;
                best = candidate;
            }
        }
        if (best == null) {
            return false;
        }
        focus = best;
        return true;
    }

    /// Zooms in the group the keyboard is on, which then has the keyboard on its largest child
    ///
    /// @return false when the keyboard is on an item or on nothing
    boolean zoomIn() {
        if (!(focus instanceof MapGroup group)) {
            return false;
        }
        path.addLast(group);
        focus = null;
        focusFirst();
        return true;
    }

    /// Zooms in a group at any depth of the shown one, a step at a time so that each Escape comes out of one; the
    /// keyboard goes to its largest child
    ///
    /// @return false when the group is not inside the shown one
    boolean zoomTo(@NotNull MapGroup group) {
        final List<MapGroup> steps = stepsTo(view(), group);
        if (steps == null || steps.isEmpty()) {
            return false;
        }
        path.addAll(steps);
        focus = null;
        focusFirst();
        return true;
    }

    /// Zooms out of the shown group, which then has the keyboard
    ///
    /// @return false when the whole map is shown
    boolean zoomOut() {
        if (!isZoomed()) {
            return false;
        }
        final MapGroup left = path.removeLast();
        focus = left;
        return true;
    }

    /// Zooms out to a group the shown one is in, which then has the keyboard on the one it was zoomed in
    ///
    /// @return false when the group is the one shown, or is not one of the [#path]
    boolean zoomOutTo(@NotNull MapGroup group) {
        final boolean above = path().stream().anyMatch(step -> step == group);
        if (!above || group == view()) {
            return false;
        }
        while (view() != group) {
            zoomOut();
        }
        return true;
    }

    /// Goes where another navigation was, in the map of newer results or of other elements: into the groups of the same
    /// names while there are, and with the keyboard on the element, or the group, it was on.
    void resume(@NotNull MapNavigation previous) {
        for (MapGroup step : previous.path().subList(1, previous.path().size())) {
            final MapGroup same = sameIn(view().groups(), step);
            if (same == null) {
                return;
            }
            path.addLast(same);
        }
        focus = switch (previous.focus()) {
            case null -> null;
            case MapGroup group -> sameIn(view().groups(), group);
            case MapItem item -> view().items().stream()
                    .filter(candidate -> candidate.element().equals(item.element())).findFirst().orElse(null);
        };
    }

    private static @Nullable MapGroup sameIn(List<MapGroup> groups, MapGroup group) {
        return groups.stream().filter(candidate -> candidate.name().equals(group.name())
                && candidate.qualifier().equals(group.qualifier())).findFirst().orElse(null);
    }

    /// @return the groups to go through from a group to another one inside it, or null when it is not inside
    private static @Nullable List<MapGroup> stepsTo(MapGroup from, MapGroup target) {
        for (MapGroup child : from.groups()) {
            if (child == target) {
                return new ArrayList<>(List.of(child));
            }
            final List<MapGroup> deeper = stepsTo(child, target);
            if (deeper != null) {
                deeper.add(0, child);
                return deeper;
            }
        }
        return null;
    }

    private static boolean contains(List<MapNode> nodes, MapNode node) {
        for (MapNode candidate : nodes) {
            if (candidate == node) {
                return true;
            }
        }
        return false;
    }

    @NotNull MapGroup root() {
        return root;
    }
}
