package stau.metro.ui.map;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.ui.LiteralText;

import java.util.ArrayList;
import java.util.List;

/// The texts of the map: tooltips, the line below it, the breadcrumb and what a screen reader says of it.
final class MapTexts {

    private MapTexts() {
    }

    /// @return the whole name of the element, what the coloring says of it, and its lines
    static @NotNull List<String> tooltipLines(@NotNull MapColoring coloring, @NotNull MapItem item) {
        final List<String> lines = new ArrayList<>();
        lines.add(item.element().name());
        lines.addAll(coloring.details().apply(item.element()));
        lines.add(lines(item.lines()));
        return List.copyOf(lines);
    }

    /// @return the lines of the tooltip as HTML, each one escaped
    static @NotNull @Nls String tooltip(@NotNull MapColoring coloring, @NotNull MapItem item) {
        return LiteralText.html(tooltipLines(coloring, item));
    }

    /// @return the tooltip of the title of a group as HTML: its name, which may be cut there, what it has, and how to
    ///         go into it
    static @NotNull @Nls String tooltip(@NotNull MapColoring coloring, @NotNull MapGroup group) {
        return LiteralText.html(List.of(groupTitle(group), contents(coloring, group),
                MetroBundle.message("map.tip.zoom")));
    }

    /// @return the line below the map for the element selected: its name without the package, what the coloring says of
    ///         it, and its lines
    static @NotNull @Nls String detail(@NotNull MapColoring coloring, @NotNull MapNode node) {
        return String.join(" · ", parts(coloring, node));
    }

    /// @return the same as sentences, for a screen reader to say when the keyboard moves to it
    static @NotNull @Nls String spoken(@NotNull MapColoring coloring, @NotNull MapNode node) {
        return String.join(". ", parts(coloring, node));
    }

    /// @param path the groups from the whole map to the one shown, which the map has just zoomed in or out to
    /// @return where the map is now and what the keyboard is on
    static @NotNull @Nls String spoken(@NotNull MapColoring coloring, @NotNull List<MapGroup> path,
                                       @NotNull MapNode node) {
        return crumbs(path).getLast() + ". " + spoken(coloring, node);
    }

    private static List<String> parts(MapColoring coloring, MapNode node) {
        final List<String> parts = new ArrayList<>();
        if (node instanceof MapItem item) {
            parts.add(item.shortName());
            parts.addAll(coloring.details().apply(item.element()));
            parts.add(lines(item.lines()));
        } else {
            parts.add(groupTitle((MapGroup) node));
            parts.add(contents(coloring, (MapGroup) node));
        }
        return parts;
    }

    /// @return the keys of the map for what the keyboard is on: an element, or a group to go into
    static @NotNull @Nls String keys(@NotNull MapNode node, boolean zoomed) {
        final String keys = MetroBundle.message(node instanceof MapItem ? "map.keys.element" : "map.keys.group");
        return zoomed ? MetroBundle.message("map.keys.out", keys) : keys;
    }

    /// @param missing the elements without code, which the map does not have
    /// @return the line below the map while nothing is selected: what it has and what it leaves out
    static @NotNull @Nls String summary(@NotNull MapColoring coloring, @NotNull MapGroup view, int missing) {
        final List<String> parts = new ArrayList<>();
        parts.add(contents(coloring, view));
        if (missing > 0) {
            parts.add(MetroBundle.message("map.missing", NumberTexts.formatCount(missing)));
        }
        if (coloring.note() != null) {
            parts.add(coloring.note());
        }
        return String.join(" · ", parts);
    }

    /// "Classes: 1,234 · 56,789 lines"
    private static @Nls String contents(MapColoring coloring, MapGroup group) {
        return MetroBundle.message("map.contents", coloring.elements(), NumberTexts.formatCount(group.itemCount()),
                lines(group.lines()));
    }

    private static @Nls String lines(long lines) {
        return MetroBundle.message("map.lines", NumberTexts.formatCount(lines), lines);
    }

    static @NotNull @Nls String accessibleName(@NotNull MapColoring coloring) {
        return MetroBundle.message("map.accessible.name", coloring.title());
    }

    static @NotNull @Nls String accessibleDescription(@NotNull MapColoring coloring, @NotNull MapGroup view) {
        final List<MapItem> items = view.allItems();
        final String count = NumberTexts.formatCount(items.size());
        if (!coloring.hasZones()) {
            return MetroBundle.message("map.accessible.plain", count, items.size());
        }
        return MetroBundle.message("map.accessible.zones", count,
                NumberTexts.formatCount(count(coloring, items, MapFill.ERROR)),
                NumberTexts.formatCount(count(coloring, items, MapFill.WARNING)), items.size());
    }

    private static long count(MapColoring coloring, List<MapItem> items, MapFill fill) {
        return items.stream().filter(item -> coloring.fillOf(item.element()) == fill).count();
    }

    /// @return what a screen reader says when the keyboard is on a rectangle: an element as its tooltip does, a group
    /// by its name, its elements and lines, and what Enter does
    static @NotNull @Nls String focusDescription(@NotNull MapColoring coloring, @NotNull MapNode node) {
        if (node instanceof MapItem item) {
            return String.join(". ", tooltipLines(coloring, item));
        }
        final MapGroup group = (MapGroup) node;
        return MetroBundle.message("map.accessible.group", groupTitle(group),
                NumberTexts.formatCount(group.itemCount()), NumberTexts.formatCount(group.lines()),
                group.itemCount(), group.lines());
    }

    /// @return where the map is zoomed in: the whole map, then each group down to the one shown
    static @NotNull List<String> crumbs(@NotNull List<MapGroup> path) {
        final List<String> names = new ArrayList<>(path.size());
        names.add(MetroBundle.message("map.root"));
        for (MapGroup group : path.subList(1, path.size())) {
            names.add(groupTitle(group));
        }
        return List.copyOf(names);
    }

    static @NotNull @Nls String breadcrumb(@NotNull List<MapGroup> path) {
        return String.join(" › ", crumbs(path));
    }

    /// @return the name of the group, with its qualifier if it has one; a text for the default package
    static @NotNull @Nls String groupTitle(@NotNull MapGroup group) {
        final String name = group.name().isEmpty() ? MetroBundle.message("map.default.package") : group.name();
        return group.qualifier().isEmpty() ? name : name + " (" + group.qualifier() + ")";
    }
}
