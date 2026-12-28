package stau.metro.ui.results;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.hotspots.Change;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotEntry;
import stau.metro.hotspots.HotSpotGroup;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.hotspots.HotSpotSection;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.hotspots.ShortExplanation;
import stau.metro.hotspots.SmellTexts;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.RowKeys;
import stau.metro.thresholds.Severity;

import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.table.AbstractTableModel;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The rows of the Summary's hot-spot table. Each column has a fixed number, whatever others there are: the Change
 * column exists only when there is a snapshot, Commits and Priority only when the commits that changed the files of
 * the hot spots were counted, and Smells only when some hot spot of the report has a design smell, shown here or not
 * ({@link #hasColumn}); the table makes only the columns that exist.
 * <p>
 * The rows are the visible ones of a tree: an element or a class with its methods beyond a threshold and, when the
 * Summary is grouped by package, the modules and the packages over them ({@link HotSpotEntry}). What a row has inside
 * comes right after it while it is expanded ({@link RowExpansion}). A row that is no hot spot itself is a context row:
 * no severity, excess, commits, priority, count or change of its own. The Smells of a row also say how many there are
 * inside, as they may be folded.
 * <p>
 * The model sorts its own rows, so a view row is a model row. The rows sort among those of the same parent, so that a
 * method never leaves its class nor a class its package. A class barely beyond a threshold must not bury its worst
 * method, which may be folded: a row has the place, the severity, the excess and the priority of the worst hot spot
 * among its own and those inside ({@link #shownAt}), and {@link #placingMethodAt} says when it is one inside. By Excess
 * and by Priority the worst is the one with the largest value; a plain excess, over a threshold of 0, goes below every
 * percentage ({@link Crossing#LARGEST_EXCESS_FIRST}). Smells sorts by how many the row has, those inside included. By
 * the other columns a row sorts by its own value; a class that is a context row, by that of its worst method (its first
 * one) and by the worst change of its methods; and a package or a module that is one, by the largest value inside. A
 * row without commits counted sorts below one with none. Ties, and the rows without sort keys, keep the order given.
 */
final class HotSpotTableModel extends AbstractTableModel {

    static final int SEVERITY_COLUMN = 0;
    static final int ELEMENT_COLUMN = 1;
    static final int LEVEL_COLUMN = 2;
    static final int EXCESS_COLUMN = 3;
    static final int COUNT_COLUMN = 4;
    static final int EXPLANATION_COLUMN = 5;
    // Only with a snapshot
    static final int CHANGE_COLUMN = 6;
    // Only with the commits counted
    static final int COMMITS_COLUMN = 7;
    static final int PRIORITY_COLUMN = 8;
    // Only with some design smell
    static final int SMELLS_COLUMN = 9;
    private static final int COLUMN_COUNT = 10;
    // The names of the columns in the saved sort, by their numbers. They are saved: they do not change
    private static final List<String> COLUMN_IDS = List.of("severity", "element", "category", "excess", "count",
            "explanation", "change", "commits", "priority", "smells");

    /**
     * What tells a row from the others, whatever rows there are around it
     *
     * @param module the module whose row the package is inside; null for any other row
     */
    record RowId(@Nullable String module, @NotNull MetricLevel level, @NotNull String element) {
    }

    // A row, visible or not: an entry of the Summary or a method of a class, which has none
    private static final class Node {
        private final @Nullable Node parent;
        private final @Nullable HotSpotEntry entry;
        private final @Nullable HotSpot hotSpot;
        private final RowId id;
        private final HotSpotTexts.Explanation explanation;
        private final String smells;
        private final int smellCount;
        // What is inside, in the order given and in the sorted one
        private List<Node> given = List.of();
        private List<Node> children = List.of();
        // The hot spot whose severity, excess and priority the row has: its own or one inside that is worse
        private HotSpot placing;
        // The position of the hot spot of the row among all of them or, for a context row, that of the next one
        private int position;

        private Node(@Nullable Node parent, HotSpotEntry entry) {
            this.parent = parent;
            this.entry = entry;
            hotSpot = entry.hotSpot();
            id = new RowId(entry.level() == MetricLevel.PACKAGE && parent != null ? parent.id.element() : null,
                    entry.level(), entry.element());
            smellCount = SmellTexts.count(entry);
            explanation = HotSpotTexts.Explanation.of(entry);
            smells = switch (entry) {
                case HotSpotGroup group -> SmellTexts.names(group);
                case HotSpotSection section -> SmellTexts.names(section);
            };
        }

        private Node(Node parent, HotSpot method) {
            this.parent = parent;
            entry = null;
            hotSpot = method;
            id = new RowId(null, method.level(), method.element());
            explanation = HotSpotTexts.Explanation.of(method);
            smells = SmellTexts.names(method.smells());
            smellCount = method.smells().size();
        }

        private boolean isMethodOfClass() {
            return entry == null;
        }

        private boolean isSection() {
            return entry instanceof HotSpotSection;
        }

        private List<HotSpot> inside() {
            return entry == null ? List.of() : entry.inside();
        }

        // The key of the expansion: that of a class alone, as it is the same row grouped by package or not
        private String key() {
            return isSection() ? id.level() + " " + (id.module() == null ? "" : id.module() + '/') + id.element()
                    : id.element();
        }
    }

    private final boolean snapshot;
    private final boolean smells;
    private ChangeFrequency frequency;
    private final RowExpansion expansion;
    private List<RowSorter.SortKey> sortKeys = List.of();
    private List<HotSpotEntry> entries;
    // The rows that are inside no other, in the order given and in the sorted one
    private List<Node> given;
    private List<Node> roots;
    // The hot spots of all the rows, visible or not, in their order
    private List<HotSpot> hotSpots;
    private List<Node> rows;

    /** Without the commits, of entries that are all those of the report */
    HotSpotTableModel(@NotNull List<? extends HotSpotEntry> entries, boolean snapshot,
                      @NotNull Set<String> expanded) {
        this(entries, snapshot, hasSmells(entries), ChangeFrequency.NONE, expanded);
    }

    /** @param expanded the keys of the classes that are expanded at first */
    HotSpotTableModel(@NotNull List<? extends HotSpotEntry> entries, boolean snapshot, boolean smells,
                      @NotNull ChangeFrequency frequency, @NotNull Set<String> expanded) {
        this(entries, snapshot, smells, frequency, new RowExpansion(expanded));
    }

    /**
     * @param smells    whether some hot spot of the report has a design smell, also when none of these entries does
     * @param frequency the commits that changed the file of each hot spot; an empty one leaves its columns out
     * @param expansion which rows are expanded, which this model changes from now on
     */
    HotSpotTableModel(@NotNull List<? extends HotSpotEntry> entries, boolean snapshot, boolean smells,
                      @NotNull ChangeFrequency frequency, @NotNull RowExpansion expansion) {
        this.snapshot = snapshot;
        this.smells = smells;
        this.frequency = frequency;
        this.expansion = expansion;
        load(entries);
    }

    private void load(List<? extends HotSpotEntry> entries) {
        this.entries = List.copyOf(entries);
        given = nodesOf(null, this.entries);
        order();
    }

    private static List<Node> nodesOf(@Nullable Node parent, List<HotSpotEntry> entries) {
        final List<Node> nodes = new ArrayList<>(entries.size());
        for (HotSpotEntry entry : entries) {
            final Node node = new Node(parent, entry);
            node.given = switch (entry) {
                case HotSpotGroup group -> group.methods().stream().map(method -> new Node(node, method)).toList();
                case HotSpotSection section -> nodesOf(node, section.entries());
            };
            nodes.add(node);
        }
        return nodes;
    }

    /** Whether some hot spot of the entries has a design smell */
    static boolean hasSmells(@NotNull List<? extends HotSpotEntry> entries) {
        return entries.stream().anyMatch(entry -> SmellTexts.count(entry) > 0);
    }

    /**
     * Replaces the rows, keeping the columns, the sort and the expanded rows: only with those of results that have the
     * columns of this model ({@link #hasColumnsOf})
     */
    void setGroups(@NotNull List<? extends HotSpotEntry> entries, @NotNull ChangeFrequency frequency) {
        this.frequency = frequency;
        load(entries);
        fireTableDataChanged();
    }

    /**
     * @return whether the columns are those of these results: with a snapshot or without one, with commits or without
     * them, with some design smell or without any
     */
    boolean hasColumnsOf(boolean snapshot, boolean smells, @NotNull ChangeFrequency frequency) {
        return this.snapshot == snapshot && this.smells == smells && this.frequency.isEmpty() == frequency.isEmpty();
    }

    /** @return whether the results have the column of that number; the table makes only those that do */
    boolean hasColumn(int column) {
        return switch (column) {
            case CHANGE_COLUMN -> snapshot;
            case COMMITS_COLUMN, PRIORITY_COLUMN -> !frequency.isEmpty();
            case SMELLS_COLUMN -> smells;
            default -> true;
        };
    }

    /** @return the name of the column in the saved sort, the same whatever its number and its header are */
    static @NotNull String columnId(int column) {
        return COLUMN_IDS.get(column);
    }

    /** @return the number of the column of that name in the saved sort; -1 when there is none */
    static int columnOf(@NotNull String id) {
        return COLUMN_IDS.indexOf(id);
    }

    @NotNull ChangeFrequency frequency() {
        return frequency;
    }

    /** @return some row has others inside */
    boolean isNested() {
        return roots.stream().anyMatch(node -> !node.children.isEmpty());
    }

    @NotNull MetricLevel levelAt(int row) {
        return rows.get(row).id.level();
    }

    /** @return the key of the row */
    @NotNull String elementAt(int row) {
        return rows.get(row).id.element();
    }

    @NotNull RowId idAt(int row) {
        return rows.get(row).id;
    }

    /** @return null for a context row */
    @Nullable HotSpot hotSpotAt(int row) {
        return rows.get(row).hotSpot;
    }

    /** @return the entry of the row; null for a method inside its class */
    @Nullable HotSpotEntry entryAt(int row) {
        return rows.get(row).entry;
    }

    /** @return the methods of the row of a class; 0 for any other row */
    int methodCount(int row) {
        return methodsAt(row).size();
    }

    /** @return the methods of the row of a class, folded or not, worst first; empty for any other row */
    @NotNull List<HotSpot> methodsAt(int row) {
        return rows.get(row).entry instanceof HotSpotGroup group ? group.methods() : List.of();
    }

    /** @return whether the row has others inside, shown or folded */
    boolean isExpandable(int row) {
        return !rows.get(row).children.isEmpty();
    }

    /** @return whether the row is a package or a module with its hot spots */
    boolean isSection(int row) {
        return rows.get(row).isSection();
    }

    /** @return how many rows the row is inside of: 0 for those that are inside none */
    int depthAt(int row) {
        int depth = 0;
        for (Node node = rows.get(row).parent; node != null; node = node.parent) {
            depth++;
        }
        return depth;
    }

    /** @return the Explanation of the row, whose text is the value of its cell */
    @NotNull HotSpotTexts.Explanation explanationAt(int row) {
        return rows.get(row).explanation;
    }

    /** @return what the cell of the Explanation of the row shows of it, by the room that it has */
    @NotNull ShortExplanation shortExplanationAt(int row) {
        final Node node = rows.get(row);
        return node.entry == null ? ShortExplanation.of(node.hotSpot) : ShortExplanation.of(node.entry, node.placing);
    }

    /** @return the method whose value the Explanation of the row of a class starts with; null for any other row */
    @Nullable HotSpot explainingMethodAt(int row) {
        final Node node = rows.get(row);
        return node.isSection() ? null : ShortExplanation.methodThatPlaces(node.hotSpot, node.placing);
    }

    /** @return the lines of the tooltip of the Explanation of the row: a line for each metric, by its full name */
    @NotNull List<String> explanationLinesAt(int row) {
        final Node node = rows.get(row);
        return switch (node.entry) {
            case null -> HotSpotTexts.explanationLines(node.hotSpot);
            case HotSpotGroup group -> HotSpotTexts.explanationLines(group);
            case HotSpotSection section -> HotSpotTexts.explanationLines(section);
        };
    }

    /** @return the lines that explain the Smells of the row; empty when it has none */
    @NotNull List<String> smellExplanationsAt(int row) {
        final Node node = rows.get(row);
        return switch (node.entry) {
            case null -> SmellTexts.explanations(node.hotSpot.smells());
            case HotSpotGroup group -> SmellTexts.explanations(group);
            case HotSpotSection section -> SmellTexts.explanations(section);
        };
    }

    /**
     * @return the hot spot whose severity, excess and priority the row shows: its own or, for a row with one inside
     * that is worse, or that is here only for what it has inside, that one. The worst is the one with the largest value
     * when the rows are sorted by Excess or by Priority, and the first of {@link HotSpot#WORST_FIRST} otherwise
     */
    @NotNull HotSpot shownAt(int row) {
        return rows.get(row).placing;
    }

    /**
     * @return the hot spot of {@link #shownAt} when it is not that of the row: a method of the class or, for a package
     * or a module, any element inside; null when the row shows its own
     */
    @Nullable HotSpot placingMethodAt(int row) {
        final HotSpot shown = shownAt(row);
        return shown == hotSpotAt(row) ? null : shown;
    }

    /** @return whether the row is a method inside its class */
    boolean isChild(int row) {
        return rows.get(row).isMethodOfClass();
    }

    boolean isExpanded(int row) {
        return isExpanded(rows.get(row));
    }

    private boolean isExpanded(Node node) {
        return !node.children.isEmpty() && expansion.isOpen(node.key(), node.isSection(), node.hotSpot == null);
    }

    /** @return the row of the class of a method row; the row itself otherwise */
    int groupRow(int row) {
        return isChild(row) ? parentRow(row) : row;
    }

    /** @return the row that the row is inside of; -1 when it is inside none */
    int parentRow(int row) {
        final Node parent = rows.get(row).parent;
        int at = row;
        while (at >= 0 && rows.get(at) != parent) {
            at--;
        }
        return at;
    }

    /**
     * @return the name of the row inside its parent: that of a method in its class ({@link HotSpotGroups#nameIn}), or
     * without the package that it is under; the shown element otherwise
     */
    @NotNull String shownName(int row) {
        final Node node = rows.get(row);
        final Node parent = node.parent;
        if (node.isMethodOfClass()) {
            return HotSpotGroups.nameIn(node.id.element(), parent.id.element());
        }
        return parent != null && parent.id.level() == MetricLevel.PACKAGE
                ? nameIn(node.id.element(), parent.id) : (String) value(node, ELEMENT_COLUMN);
    }

    /** @return the name that a hot spot inside the row has there: "sign()" in its class, "Order.sign()" in its package */
    @NotNull String nameInside(int row, @NotNull HotSpot hotSpot) {
        final Node node = rows.get(row);
        if (!node.isSection()) {
            return HotSpotGroups.nameIn(hotSpot.element(), node.id.element());
        }
        return node.id.level() == MetricLevel.PACKAGE ? nameIn(hotSpot.element(), node.id) : hotSpot.element();
    }

    // Without the package, nor the qualifier that only names the module whose row the package is inside of
    private static String nameIn(String element, RowId ofPackage) {
        final String plain = RowKeys.plain(element);
        final String qualifier = RowKeys.qualifierOf(element);
        final String shownQualifier = ofPackage.module() != null
                && element.equals(RowKeys.qualified(plain, ofPackage.module())) ? "" : qualifier;
        final String prefix = ofPackage.element() + '.';
        return (plain.startsWith(prefix) ? plain.substring(prefix.length()) : plain) + shownQualifier;
    }

    /** @return the row of the element, or the one it is folded in; -1 when it is not in the rows */
    int rowOf(@NotNull MetricLevel level, @NotNull String element) {
        // A package may have a row in each module and another one of its own values: that one goes first
        final Predicate<Node> isElement = node -> node.id.level() == level && node.id.element().equals(element);
        final int own = visibleRowOf(node -> isElement.test(node) && node.hotSpot != null);
        return own >= 0 ? own : visibleRowOf(isElement);
    }

    /** @return the row of that id or, when it is gone, the one of its element, as {@link #rowOf} */
    int rowOf(@NotNull RowId id) {
        final int same = visibleRowOf(node -> node.id.equals(id));
        return same >= 0 ? same : rowOf(id.level(), id.element());
    }

    // The first row that is of the node, or that has it folded inside
    private int visibleRowOf(Predicate<Node> wanted) {
        for (int row = 0; row < rows.size(); row++) {
            if (wanted.test(rows.get(row))) {
                return row;
            }
        }
        final Node folded = find(roots, wanted);
        for (Node node = folded; node != null; node = node.parent) {
            final int row = rows.indexOf(node);
            if (row >= 0) {
                return row;
            }
        }
        return -1;
    }

    private static @Nullable Node find(List<Node> nodes, Predicate<Node> wanted) {
        for (Node node : nodes) {
            final Node found = wanted.test(node) ? node : find(node.children, wanted);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * @return the hot spots in the order of the rows with every row expanded: each one that is a hot spot itself, then
     * those inside it. Context rows are left out. Next Hot Spot and Previous Hot Spot go through them in this order.
     */
    @NotNull List<HotSpot> hotSpotsInOrder() {
        return hotSpots;
    }

    /**
     * @return the position in {@link #hotSpotsInOrder} of the hot spot of the row; for a context row, the position of
     * the first one inside, which comes right after it
     */
    int orderOf(int row) {
        return rows.get(row).position;
    }

    /** Expands or collapses a row with others inside; does nothing for any other row */
    void setExpanded(int row, boolean expand) {
        if (!isExpandable(row) || isExpanded(row) == expand) {
            return;
        }
        final Node node = rows.get(row);
        expansion.setOpen(node.key(), node.isSection(), expand);
        rebuildRows();
        fireTableDataChanged();
    }

    /** Expands the rows that a hot spot is inside of, and returns its row */
    int reveal(@NotNull HotSpot hotSpot) {
        final Node node = find(roots, candidate -> candidate.hotSpot == hotSpot);
        if (node == null) {
            throw new IllegalArgumentException("No hot spot " + hotSpot.element());
        }
        if (!rows.contains(node)) {
            for (Node parent = node.parent; parent != null; parent = parent.parent) {
                expansion.setOpen(parent.key(), parent.isSection(), true);
            }
            rebuildRows();
            fireTableDataChanged();
        }
        return rows.indexOf(node);
    }

    /**
     * @return a model of the same hot spots, sorted the same way, with every row expanded: the rows the table would
     * show after Expand All, without expanding this one
     */
    @NotNull HotSpotTableModel expandedCopy() {
        final RowExpansion all = new RowExpansion(Set.of());
        all.setOpening(RowExpansion.Opening.ALL);
        final HotSpotTableModel copy = new HotSpotTableModel(entries, snapshot, smells, frequency, all);
        copy.sortKeys = sortKeys;
        copy.order();
        return copy;
    }

    void expandAll() {
        setAllExpanded(roots, true);
        rebuildRows();
        fireTableDataChanged();
    }

    /** Collapses every row, also the classes inside a package */
    void collapseAll() {
        setAllExpanded(roots, false);
        rebuildRows();
        fireTableDataChanged();
    }

    private void setAllExpanded(List<Node> nodes, boolean expand) {
        for (Node node : nodes) {
            if (!node.children.isEmpty()) {
                expansion.setOpen(node.key(), node.isSection(), expand);
                setAllExpanded(node.children, expand);
            }
        }
    }

    /** @return whether some row with others inside is collapsed, or is expanded: what Expand All or Collapse All change */
    boolean canSetAllExpanded(boolean expand) {
        return canSetAllExpanded(roots, expand);
    }

    private boolean canSetAllExpanded(List<Node> nodes, boolean expand) {
        return nodes.stream().anyMatch(node -> !node.children.isEmpty()
                && (isExpanded(node) != expand || canSetAllExpanded(node.children, expand)));
    }

    /** @return the keys of the classes that the user expanded, a copy */
    @NotNull Set<String> expanded() {
        return expansion.openClasses();
    }

    @NotNull RowExpansion expansion() {
        return expansion;
    }

    @NotNull List<RowSorter.SortKey> sortKeys() {
        return sortKeys;
    }

    /** Sorts the rows, and those inside each, by the keys; without keys, the default order */
    void sort(@NotNull List<? extends RowSorter.SortKey> keys) {
        sortKeys = List.copyOf(keys);
        order();
        fireTableDataChanged();
    }

    private void order() {
        final Comparator<HotSpot> worst = worst();
        given.forEach(node -> place(node, worst));
        roots = sorted(given, comparator());
        final List<HotSpot> inOrder = new ArrayList<>();
        number(roots, inOrder);
        hotSpots = List.copyOf(inOrder);
        rebuildRows();
    }

    // Always from the order given, which ties keep, whatever the last sort was
    private static List<Node> sorted(List<Node> given, Comparator<Node> comparator) {
        final List<Node> sorted = new ArrayList<>(given);
        sorted.sort(comparator);
        sorted.forEach(node -> node.children = sorted(node.given, comparator));
        return sorted;
    }

    private static void number(List<Node> nodes, List<HotSpot> hotSpots) {
        for (Node node : nodes) {
            node.position = hotSpots.size();
            if (node.hotSpot != null) {
                hotSpots.add(node.hotSpot);
            }
            number(node.children, hotSpots);
        }
    }

    private void rebuildRows() {
        final List<Node> visible = new ArrayList<>();
        addVisible(roots, visible);
        rows = visible;
    }

    private void addVisible(List<Node> nodes, List<Node> visible) {
        for (Node node : nodes) {
            visible.add(node);
            if (isExpanded(node)) {
                addVisible(node.children, visible);
            }
        }
    }

    private Comparator<Node> comparator() {
        Comparator<Node> comparator = (first, second) -> 0;
        for (RowSorter.SortKey key : sortKeys) {
            if (key.getSortOrder() == SortOrder.UNSORTED || !hasColumn(key.getColumn())) {
                continue;
            }
            final Comparator<Node> byColumn = byColumn(key.getColumn());
            comparator = comparator.thenComparing(
                    key.getSortOrder() == SortOrder.DESCENDING ? byColumn.reversed() : byColumn);
        }
        return comparator;
    }

    private Comparator<Node> byColumn(int column) {
        return switch (column) {
            case SEVERITY_COLUMN -> Comparator.comparing(node -> node.placing.severity());
            case EXCESS_COLUMN -> Comparator.comparing(node -> node.placing.mostExceeded(),
                    Crossing.LARGEST_EXCESS_FIRST.reversed());
            case PRIORITY_COLUMN -> Comparator.comparing(node -> frequency.priorityOf(node.placing),
                    Comparator.nullsFirst(Double::compare));
            case COUNT_COLUMN -> Comparator.comparing(node -> ranked(node, HotSpot::count),
                    Comparator.nullsFirst(Integer::compare));
            case CHANGE_COLUMN -> Comparator.comparing(HotSpotTableModel::change);
            case COMMITS_COLUMN -> Comparator.comparing(node -> ranked(node, frequency::commitsOf),
                    Comparator.nullsFirst(Integer::compare));
            case SMELLS_COLUMN -> Comparator.comparingInt(node -> node.smellCount);
            default -> Comparator.comparing(node -> (String) value(node, column), StringUtil::naturalCompare);
        };
    }

    // What makes a hot spot the worst of a row, by the column the rows are sorted by first
    private Comparator<HotSpot> worst() {
        final int column = sortKeys.stream().filter(key -> key.getSortOrder() != SortOrder.UNSORTED)
                .mapToInt(RowSorter.SortKey::getColumn).findFirst().orElse(-1);
        return switch (column) {
            case EXCESS_COLUMN -> Comparator.comparing(HotSpot::mostExceeded, Crossing.LARGEST_EXCESS_FIRST);
            case PRIORITY_COLUMN -> Comparator.comparing(frequency::priorityOf,
                    Comparator.nullsLast(Comparator.<Double>reverseOrder()));
            default -> HotSpot.WORST_FIRST;
        };
    }

    // The worst hot spot of the row and of those inside: its own when one inside is only as bad
    private static void place(Node node, Comparator<HotSpot> worst) {
        node.placing = node.hotSpot;
        for (Node child : node.given) {
            place(child, worst);
            if (node.placing == null || worst.compare(child.placing, node.placing) < 0) {
                node.placing = child.placing;
            }
        }
    }

    // The number a row sorts by in the other columns: its own, that of the worst method of a class that is a context
    // row, or the largest one inside a package or a module
    private static @Nullable Integer ranked(Node node, Function<HotSpot, @Nullable Integer> number) {
        if (node.hotSpot != null) {
            return number.apply(node.hotSpot);
        }
        final List<HotSpot> inside = node.inside();
        return node.isSection()
                ? inside.stream().map(number).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null)
                : number.apply(inside.get(0));
    }

    private static Change change(Node node) {
        return node.hotSpot != null ? node.hotSpot.change() : node.inside().stream()
                .map(HotSpot::change).max(Comparator.naturalOrder()).orElse(Change.NONE);
    }

    @Override
    public int getRowCount() {
        return rows.size();
    }

    /** @return how many numbers the columns have, whether the results have each of them or not */
    @Override
    public int getColumnCount() {
        return COLUMN_COUNT;
    }

    @Override
    public String getColumnName(int column) {
        return switch (column) {
            case SEVERITY_COLUMN -> "";
            case ELEMENT_COLUMN -> MetroBundle.message("summary.column.element");
            case LEVEL_COLUMN -> MetroBundle.message("summary.column.category");
            case EXCESS_COLUMN -> MetroBundle.message("summary.column.excess");
            case COUNT_COLUMN -> MetroBundle.message("summary.column.count");
            case EXPLANATION_COLUMN -> MetroBundle.message("summary.column.explanation");
            case COMMITS_COLUMN -> MetroBundle.message("summary.column.commits");
            case PRIORITY_COLUMN -> MetroBundle.message("summary.column.priority");
            case SMELLS_COLUMN -> MetroBundle.message("summary.column.smells");
            default -> MetroBundle.message("summary.column.change");   // CHANGE_COLUMN
        };
    }

    @Override
    public Class<?> getColumnClass(int column) {
        return switch (column) {
            case SEVERITY_COLUMN -> Severity.class;
            case EXCESS_COLUMN, PRIORITY_COLUMN -> Double.class;
            case COUNT_COLUMN, COMMITS_COLUMN -> Integer.class;
            default -> String.class;
        };
    }

    @Override
    public Object getValueAt(int row, int column) {
        return value(rows.get(row), column);
    }

    private @Nullable Object value(Node node, int column) {
        final HotSpot hotSpot = node.hotSpot;
        return switch (column) {
            case ELEMENT_COLUMN -> name(node.id.level(), node.id.element());
            case LEVEL_COLUMN -> HotSpotTexts.level(node.id.level());
            case EXPLANATION_COLUMN -> node.explanation.text();
            case SMELLS_COLUMN -> node.smells;
            case CHANGE_COLUMN -> hotSpot == null ? "" : HotSpotTexts.change(hotSpot.change());
            // the columns of the values beyond a threshold, and those of the commits: none for a context row
            case SEVERITY_COLUMN -> hotSpot == null ? null : hotSpot.severity();
            // the renderer writes it as HotSpotTexts#excess
            case EXCESS_COLUMN -> hotSpot == null ? null : (Object) hotSpot.maxExcess();
            case COUNT_COLUMN -> hotSpot == null ? null : (Object) hotSpot.count();
            // null, an empty cell, without a count
            case COMMITS_COLUMN -> hotSpot == null ? null : frequency.commitsOf(hotSpot);
            default -> hotSpot == null ? null : frequency.priorityOf(hotSpot);   // PRIORITY_COLUMN
        };
    }

    /**
     * @return the name that an element has in the Element column: its key, but for the project, which is in the plugin
     * language as {@link MetricTableModel#getElementText} shows it, and for the default package, whose key is empty
     */
    static @NotNull String name(@NotNull MetricLevel level, @NotNull String element) {
        if (level == MetricLevel.PROJECT) {
            return MetroBundle.message("ui.element.project");
        }
        return level == MetricLevel.PACKAGE && element.isEmpty()
                ? MetroBundle.message("map.default.package") : element;
    }
}
