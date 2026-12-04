package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.MetricLevel;
import stau.metro.ui.results.ChartElement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/// A group of the map (a package, or a file of a package) or, without a name, the whole map. It has groups or
/// items, not both; both go from the largest to the smallest, then by name.
///
/// @param lines     the lines of everything inside
/// @param qualifier what tells a file group apart from another file of the same name in the same package: the
///                  source root, shortened to what differs; empty when the name is enough
record MapGroup(@NotNull String name, @NotNull List<MapGroup> groups, @NotNull List<MapItem> items, long lines,
                @NotNull String qualifier) implements MapNode {

    MapGroup(@NotNull String name, @NotNull List<MapGroup> groups, @NotNull List<MapItem> items, long lines) {
        this(name, groups, items, lines, "");
    }

    private static final Comparator<MapGroup> GROUP_ORDER =
            Comparator.comparingLong(MapGroup::lines).reversed().thenComparing(MapGroup::name);
    private static final Comparator<MapItem> ITEM_ORDER =
            Comparator.comparingInt(MapItem::lines).reversed().thenComparing(item -> item.element().name());

    /// The map of the elements that have a span: package > class for classes and interfaces,
    /// package > file > method for methods. The elements without a span are left out.
    static @NotNull MapGroup of(@NotNull MetricLevel level, boolean thresholds,
                                @NotNull List<ChartElement> elements, @NotNull Map<String, CodeSpan> spans) {
        final List<ChartElement> mapped = new ArrayList<>();
        final Map<String, CodeSpan> mappedSpans = new HashMap<>();
        for (ChartElement element : elements) {
            final CodeSpan span = spans.get(element.name());
            if (span != null && mappedSpans.putIfAbsent(element.name(), span) == null) {
                mapped.add(element);
            }
        }
        final Map<String, Integer> lines = CodeSpans.ownLines(mappedSpans);
        final Map<String, MapFill> fills = MapFills.of(mapped, thresholds);
        final boolean byFile = level == MetricLevel.METHOD;
        // package > file path (or "" when there are no files) > items; the path, not the name, tells files apart
        final Map<String, Map<String, List<MapItem>>> packages = new TreeMap<>();
        for (ChartElement element : mapped) {
            final CodeSpan span = mappedSpans.get(element.name());
            final MapItem item = new MapItem(element, shortName(element.name(), span.packageName()),
                    lines.get(element.name()), fills.get(element.name()));
            packages.computeIfAbsent(span.packageName(), name -> new TreeMap<>())
                    .computeIfAbsent(byFile ? span.path() : "", name -> new ArrayList<>())
                    .add(item);
        }
        final List<MapGroup> packageGroups = new ArrayList<>(packages.size());
        for (Map.Entry<String, Map<String, List<MapItem>>> aPackage : packages.entrySet()) {
            if (byFile) {
                final List<MapGroup> files = new ArrayList<>(aPackage.getValue().size());
                for (Map.Entry<String, List<MapItem>> file : aPackage.getValue().entrySet()) {
                    files.add(leaf(file.getKey(), file.getValue()));
                }
                qualify(files, aPackage.getKey());
                packageGroups.add(parent(aPackage.getKey(), files));
            } else {
                packageGroups.add(leaf(aPackage.getKey(), aPackage.getValue().get("")));
            }
        }
        return parent("", packageGroups);
    }

    /// A leaf; a file leaf is named by the path of its file at first, and [#qualify] shortens it
    private static MapGroup leaf(String name, List<MapItem> items) {
        items.sort(ITEM_ORDER);
        long lines = 0;
        for (MapItem item : items) {
            lines += item.lines();
        }
        return new MapGroup(name, List.of(), List.copyOf(items), lines);
    }

    /// Names the file groups by the name of the file, and gives a qualifier to those that share it
    private static void qualify(List<MapGroup> files, String packageName) {
        final Map<String, List<String>> pathsByName = new HashMap<>();
        for (MapGroup file : files) {
            pathsByName.computeIfAbsent(fileName(file.name()), name -> new ArrayList<>()).add(file.name());
        }
        for (int i = 0; i < files.size(); i++) {
            final String path = files.get(i).name();
            final List<String> same = pathsByName.get(fileName(path));
            final String qualifier = same.size() < 2 ? "" : root(path, packageName, same.stream()
                    .map(other -> root(other, packageName, List.of())).toList());
            final MapGroup file = files.get(i);
            files.set(i, new MapGroup(fileName(path), file.groups(), file.items(), file.lines(), qualifier));
        }
    }

    private static String fileName(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /// The directory of the file without the directories of its package, or all of it when `others` is empty;
    /// otherwise as few of its last segments as tell it apart from the other roots.
    private static String root(String path, String packageName, List<String> others) {
        final String parent = path.substring(0, Math.max(0, path.lastIndexOf('/')));
        final String packagePath = '/' + packageName.replace('.', '/');
        final String directory = !packageName.isEmpty() && parent.endsWith(packagePath)
                ? parent.substring(0, parent.length() - packagePath.length()) : parent;
        if (others.isEmpty()) {
            return directory;
        }
        final String[] segments = directory.split("/");
        for (int count = 1; count < segments.length; count++) {
            final String tail = String.join("/", List.of(segments).subList(segments.length - count, segments.length));
            if (others.stream().filter(other -> other.equals(directory) || other.endsWith('/' + tail)).count() < 2) {
                return tail;
            }
        }
        return directory;
    }

    private static MapGroup parent(String name, List<MapGroup> groups) {
        groups.sort(GROUP_ORDER);
        long lines = 0;
        for (MapGroup group : groups) {
            lines += group.lines();
        }
        return new MapGroup(name, List.copyOf(groups), List.of(), lines);
    }

    private static String shortName(String name, String packageName) {
        final String prefix = packageName + ".";
        return !packageName.isEmpty() && name.startsWith(prefix) ? name.substring(prefix.length()) : name;
    }

    /// @return every item inside, at any depth
    @NotNull List<MapItem> allItems() {
        final List<MapItem> all = new ArrayList<>(items);
        for (MapGroup group : groups) {
            all.addAll(group.allItems());
        }
        return all;
    }
}
