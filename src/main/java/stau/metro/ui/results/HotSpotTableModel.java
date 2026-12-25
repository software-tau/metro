package stau.metro.ui.results;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.hotspots.Change;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotGroup;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.hotspots.SmellTexts;
import stau.metro.i18n.MetroBundle;
import stau.metro.thresholds.Severity;

import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.table.AbstractTableModel;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The rows of the Summary's hot-spot table. Each column has a fixed number, whatever others there are: the Change
 * column exists only when there is a snapshot, Commits and Priority only when the commits that changed the files of
 * the hot spots were counted, and Smells only when some hot spot of the report has a design smell, shown here or not
 * ({@link #hasColumn}); the table makes only the columns that exist.
 * <p>
 * The rows are the visible ones: a row per group (an element, or a class or interface with its methods beyond a
 * threshold) and, while a group is expanded, the rows of its methods right after it. A group that is no hot spot
 * itself is a context row: no severity, excess, commits, priority, count or change of its own. The Smells of a group
 * also say how many its methods have, as they may be folded.
 * <p>
 * The model sorts its own rows, so a view row is a model row. The groups sort among them and the methods by the same
 * column inside their group, so that a method never leaves its class. A class barely beyond a threshold must not bury
 * its worst method, which may be folded: the row of a group has the place, the severity, the excess and the priority of
 * the worst hot spot among its own and those of its methods ({@link #shownAt}), and {@link #placingMethodAt} says when
 * it is a method. By Excess and by Priority the worst is the one with the largest value; a plain excess, over a
 * threshold of 0, goes below every percentage ({@link Crossing#LARGEST_EXCESS_FIRST}). Smells sorts by how
 * many the row has, those of the methods of a group included. By the other columns a group sorts by the value of its
 * row, and a context row by that of its worst method (its first one) and by the worst change of its methods. A row
 * without commits counted sorts below one with none. Ties, and the rows without sort keys, keep the order given: the
 * groups as they come and the methods as their group lists them.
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

    // A row: a group (method < 0) or one of its methods
    private record Row(int group, int method) {
        boolean isChild() {
            return method >= 0;
        }
    }

    private final boolean snapshot;
    private final boolean smells;
    private ChangeFrequency frequency;
    // The keys of the expanded classes, also those that are no longer a group
    private final Set<String> expanded;
    private List<RowSorter.SortKey> sortKeys = List.of();
    private List<HotSpotGroup> groups;
    private List<String> groupExplanations;
    private List<List<String>> methodExplanations;
    // The groups and, for each group, its methods, in the sorted order
    private List<Integer> groupOrder;
    private List<List<Integer>> methodOrder;
    // The hot spot whose severity, excess and priority the row of each group has: its own or a method that is worse
    private List<HotSpot> placing;
    private List<Row> rows;

    /** Without the commits, of groups that are all those of the report */
    HotSpotTableModel(@NotNull List<HotSpotGroup> groups, boolean snapshot, @NotNull Set<String> expanded) {
        this(groups, snapshot, hasSmells(groups), ChangeFrequency.NONE, expanded);
    }

    /**
     * @param smells    whether some hot spot of the report has a design smell, also when none of these groups does
     * @param frequency the commits that changed the file of each hot spot; an empty one leaves its columns out
     */
    HotSpotTableModel(@NotNull List<HotSpotGroup> groups, boolean snapshot, boolean smells,
                      @NotNull ChangeFrequency frequency, @NotNull Set<String> expanded) {
        this.snapshot = snapshot;
        this.smells = smells;
        this.frequency = frequency;
        this.expanded = new HashSet<>(expanded);
        load(groups);
    }

    private void load(List<HotSpotGroup> groups) {
        this.groups = groups;
        groupExplanations = groups.stream().map(HotSpotTexts::explanation).toList();
        methodExplanations = groups.stream()
                .map(group -> group.methods().stream().map(HotSpotTexts::explanation).toList()).toList();
        order();
    }

    /** Whether some hot spot of the groups has a design smell */
    static boolean hasSmells(@NotNull List<HotSpotGroup> groups) {
        return groups.stream().anyMatch(group -> SmellTexts.count(group) > 0);
    }

    /**
     * Replaces the rows, keeping the columns, the sort and the expanded classes: only with those of results that have
     * the columns of this model ({@link #hasColumnsOf})
     */
    void setGroups(@NotNull List<HotSpotGroup> groups, @NotNull ChangeFrequency frequency) {
        this.frequency = frequency;
        load(groups);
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

    /** @return some group has methods */
    boolean isNested() {
        return groups.stream().anyMatch(group -> !group.methods().isEmpty());
    }

    @NotNull MetricLevel levelAt(int row) {
        final HotSpot hotSpot = hotSpotAt(row);
        return hotSpot == null ? groups.get(rows.get(row).group()).level() : hotSpot.level();
    }

    /** @return the key of the row */
    @NotNull String elementAt(int row) {
        final HotSpot hotSpot = hotSpotAt(row);
        return hotSpot == null ? groups.get(rows.get(row).group()).element() : hotSpot.element();
    }

    /** @return null for a context row */
    @Nullable HotSpot hotSpotAt(int row) {
        return hotSpot(rows.get(row));
    }

    /** @return the methods of a group row; 0 for any other row */
    int methodCount(int row) {
        return methodsAt(row).size();
    }

    /** @return the methods of a group row, folded or not, worst first; empty for any other row */
    @NotNull List<HotSpot> methodsAt(int row) {
        final Row at = rows.get(row);
        return at.isChild() ? List.of() : groups.get(at.group()).methods();
    }

    /** @return the lines of the tooltip of the Explanation of the row: a line for each metric, by its full name */
    @NotNull List<String> explanationLinesAt(int row) {
        final Row at = rows.get(row);
        final HotSpotGroup group = groups.get(at.group());
        return at.isChild() ? HotSpotTexts.explanationLines(group.methods().get(at.method()))
                : HotSpotTexts.explanationLines(group);
    }

    /** @return the lines that explain the Smells of the row; empty when it has none */
    @NotNull List<String> smellExplanationsAt(int row) {
        final Row at = rows.get(row);
        final HotSpotGroup group = groups.get(at.group());
        return at.isChild() ? SmellTexts.explanations(group.methods().get(at.method()).smells())
                : SmellTexts.explanations(group);
    }

    /**
     * @return the hot spot whose severity, excess and priority the row shows: its own or, for a class with a method
     * that is worse, or that is here only for its methods, that method. The worst is the one with the largest value
     * when the rows are sorted by Excess or by Priority, and the first of {@link HotSpot#WORST_FIRST} otherwise
     */
    @NotNull HotSpot shownAt(int row) {
        return shown(rows.get(row));
    }

    /** @return the method of {@link #shownAt}, whose values are not those of the row; null when it shows its own */
    @Nullable HotSpot placingMethodAt(int row) {
        final HotSpot shown = shownAt(row);
        return shown == hotSpotAt(row) ? null : shown;
    }

    boolean isChild(int row) {
        return rows.get(row).isChild();
    }

    boolean isExpanded(int row) {
        return methodCount(row) > 0 && expanded.contains(groups.get(rows.get(row).group()).element());
    }

    /** @return the row of the group of a method row; the row itself otherwise */
    int groupRow(int row) {
        if (!isChild(row)) {
            return row;
        }
        final int group = rows.get(row).group();
        int at = row;
        while (rows.get(at).isChild() || rows.get(at).group() != group) {
            at--;
        }
        return at;
    }

    /** @return the name of a method row inside its class ({@link HotSpotGroups#nameIn}); the shown element otherwise */
    @NotNull String shownName(int row) {
        final Row at = rows.get(row);
        if (at.isChild()) {
            return HotSpotGroups.nameIn(elementAt(row), groups.get(at.group()).element());
        }
        return (String) getValueAt(row, ELEMENT_COLUMN);
    }

    /** @return the row of the element, or of its class when that is collapsed; -1 when it is not in the rows */
    int rowOf(@NotNull MetricLevel level, @NotNull String element) {
        for (int row = 0; row < rows.size(); row++) {
            if (levelAt(row) == level && elementAt(row).equals(element)) {
                return row;
            }
        }
        for (int row = 0; row < rows.size(); row++) {
            if (!isChild(row) && groups.get(rows.get(row).group()).methods().stream()
                    .anyMatch(method -> method.level() == level && method.element().equals(element))) {
                return row;
            }
        }
        return -1;
    }

    /**
     * @return the hot spots in the order of the rows with every class expanded: each group that is a hot spot itself,
     * then its methods. Context rows are left out. Next Hot Spot and Previous Hot Spot go through them in this order.
     */
    @NotNull List<HotSpot> hotSpotsInOrder() {
        final List<HotSpot> hotSpots = new ArrayList<>();
        for (int group : groupOrder) {
            final HotSpot hotSpot = groups.get(group).hotSpot();
            if (hotSpot != null) {
                hotSpots.add(hotSpot);
            }
            for (int method : methodOrder.get(group)) {
                hotSpots.add(groups.get(group).methods().get(method));
            }
        }
        return hotSpots;
    }

    /**
     * @return the position in {@link #hotSpotsInOrder} of the hot spot of the row; for a context row, the position of
     * its first method, which comes right after it
     */
    int orderOf(int row) {
        final Row at = rows.get(row);
        int position = 0;
        for (int group : groupOrder) {
            final List<Integer> methods = methodOrder.get(group);
            final boolean hotSpot = groups.get(group).hotSpot() != null;
            if (group == at.group()) {
                return at.isChild() ? position + (hotSpot ? 1 : 0) + methods.indexOf(at.method()) : position;
            }
            position += (hotSpot ? 1 : 0) + methods.size();
        }
        throw new IllegalArgumentException("No row " + row);
    }

    /** Expands or collapses a group row with methods; does nothing for any other row */
    void setExpanded(int row, boolean expand) {
        if (methodCount(row) == 0 || isExpanded(row) == expand) {
            return;
        }
        final String element = groups.get(rows.get(row).group()).element();
        if (expand) {
            expanded.add(element);
        } else {
            expanded.remove(element);
        }
        rebuildRows();
        fireTableDataChanged();
    }

    /**
     * @return a model of the same hot spots, sorted the same way, with every class expanded: the rows the table would
     * show after Expand All, without expanding this one
     */
    @NotNull HotSpotTableModel expandedCopy() {
        final Set<String> all = new HashSet<>();
        for (HotSpotGroup group : groups) {
            if (!group.methods().isEmpty()) {
                all.add(group.element());
            }
        }
        final HotSpotTableModel copy = new HotSpotTableModel(groups, snapshot, smells, frequency, all);
        copy.sortKeys = sortKeys;
        copy.order();
        return copy;
    }

    void expandAll() {
        for (HotSpotGroup group : groups) {
            if (!group.methods().isEmpty()) {
                expanded.add(group.element());
            }
        }
        rebuildRows();
        fireTableDataChanged();
    }

    void collapseAll() {
        expanded.clear();
        rebuildRows();
        fireTableDataChanged();
    }

    /** @return the keys of the expanded classes, a copy */
    @NotNull Set<String> expanded() {
        return Set.copyOf(expanded);
    }

    @NotNull List<RowSorter.SortKey> sortKeys() {
        return sortKeys;
    }

    /** Sorts the groups, and the methods inside each, by the keys; without keys, the default order */
    void sort(@NotNull List<? extends RowSorter.SortKey> keys) {
        sortKeys = List.copyOf(keys);
        order();
        fireTableDataChanged();
    }

    private void order() {
        placing = groups.stream().map(this::placing).toList();
        final Comparator<Row> comparator = comparator();
        final List<Row> groupRows = new ArrayList<>(groups.size());
        final List<List<Integer>> methods = new ArrayList<>(groups.size());
        for (int group = 0; group < groups.size(); group++) {
            groupRows.add(new Row(group, -1));
            final List<Row> methodRows = new ArrayList<>();
            for (int method = 0; method < groups.get(group).methods().size(); method++) {
                methodRows.add(new Row(group, method));
            }
            methodRows.sort(comparator.thenComparingInt(Row::method));
            methods.add(methodRows.stream().map(Row::method).toList());
        }
        groupRows.sort(comparator.thenComparingInt(Row::group));
        groupOrder = groupRows.stream().map(Row::group).toList();
        methodOrder = methods;
        rebuildRows();
    }

    private void rebuildRows() {
        final List<Row> visible = new ArrayList<>();
        for (int group : groupOrder) {
            visible.add(new Row(group, -1));
            if (expanded.contains(groups.get(group).element())) {
                for (int method : methodOrder.get(group)) {
                    visible.add(new Row(group, method));
                }
            }
        }
        rows = visible;
    }

    private Comparator<Row> comparator() {
        Comparator<Row> comparator = (first, second) -> 0;
        for (RowSorter.SortKey key : sortKeys) {
            if (key.getSortOrder() == SortOrder.UNSORTED || !hasColumn(key.getColumn())) {
                continue;
            }
            final Comparator<Row> byColumn = byColumn(key.getColumn());
            comparator = comparator.thenComparing(
                    key.getSortOrder() == SortOrder.DESCENDING ? byColumn.reversed() : byColumn);
        }
        return comparator;
    }

    private Comparator<Row> byColumn(int column) {
        return switch (column) {
            case SEVERITY_COLUMN -> Comparator.comparing(row -> shown(row).severity());
            case EXCESS_COLUMN -> Comparator.comparing(row -> shown(row).mostExceeded(),
                    Crossing.LARGEST_EXCESS_FIRST.reversed());
            case PRIORITY_COLUMN -> Comparator.comparing(row -> frequency.priorityOf(shown(row)),
                    Comparator.nullsFirst(Double::compare));
            case COUNT_COLUMN -> Comparator.comparingInt(row -> ranked(row).count());
            case CHANGE_COLUMN -> Comparator.comparing(this::change);
            case COMMITS_COLUMN -> Comparator.comparing(row -> frequency.commitsOf(ranked(row)),
                    Comparator.nullsFirst(Integer::compare));
            case SMELLS_COLUMN -> Comparator.comparingInt(this::smellCount);
            default -> Comparator.comparing(row -> (String) value(row, column), StringUtil::naturalCompare);
        };
    }

    private HotSpot shown(Row row) {
        return row.isChild() ? groups.get(row.group()).methods().get(row.method()) : placing.get(row.group());
    }

    // The worst hot spot of a group, by the column the rows are sorted by first: its own when a method is only as bad
    private HotSpot placing(HotSpotGroup group) {
        final int column = sortKeys.stream().filter(key -> key.getSortOrder() != SortOrder.UNSORTED)
                .mapToInt(RowSorter.SortKey::getColumn).findFirst().orElse(-1);
        final Comparator<HotSpot> worst = switch (column) {
            case EXCESS_COLUMN -> Comparator.comparing(HotSpot::mostExceeded, Crossing.LARGEST_EXCESS_FIRST);
            case PRIORITY_COLUMN -> Comparator.comparing(frequency::priorityOf,
                    Comparator.nullsLast(Comparator.<Double>reverseOrder()));
            default -> HotSpot.WORST_FIRST;
        };
        HotSpot placing = group.hotSpot();
        for (HotSpot method : group.methods()) {
            if (placing == null || worst.compare(method, placing) < 0) {
                placing = method;
            }
        }
        return placing;
    }

    // The hot spot a row sorts by in the other columns: its own, or the worst method of a context row
    private HotSpot ranked(Row row) {
        final HotSpot hotSpot = hotSpot(row);
        return hotSpot == null ? groups.get(row.group()).methods().get(0) : hotSpot;
    }

    private int smellCount(Row row) {
        final HotSpotGroup group = groups.get(row.group());
        return row.isChild() ? group.methods().get(row.method()).smells().size() : SmellTexts.count(group);
    }

    private Change change(Row row) {
        final HotSpot hotSpot = hotSpot(row);
        return hotSpot != null ? hotSpot.change() : groups.get(row.group()).methods().stream()
                .map(HotSpot::change).max(Comparator.naturalOrder()).orElse(Change.NONE);
    }

    private @Nullable HotSpot hotSpot(Row row) {
        final HotSpotGroup group = groups.get(row.group());
        return row.isChild() ? group.methods().get(row.method()) : group.hotSpot();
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

    private Object value(Row row, int column) {
        final HotSpotGroup group = groups.get(row.group());
        final HotSpot hotSpot = hotSpot(row);
        if (hotSpot == null) {
            // a context row: a class listed only for its methods
            return switch (column) {
                case ELEMENT_COLUMN -> group.element();
                case LEVEL_COLUMN -> HotSpotTexts.level(group.level());
                case EXPLANATION_COLUMN -> groupExplanations.get(row.group());
                case SMELLS_COLUMN -> SmellTexts.names(group);
                case CHANGE_COLUMN -> "";
                default -> null;   // the columns of the values beyond a threshold, and those of the commits
            };
        }
        return switch (column) {
            case SEVERITY_COLUMN -> hotSpot.severity();
            // the project row in the plugin language, as MetricTableModel#getElementText shows it
            case ELEMENT_COLUMN -> hotSpot.level() == MetricLevel.PROJECT
                    ? MetroBundle.message("ui.element.project") : hotSpot.element();
            case LEVEL_COLUMN -> HotSpotTexts.level(hotSpot.level());
            // the renderer writes it as HotSpotTexts#excess
            case EXCESS_COLUMN -> hotSpot.maxExcess();
            case COUNT_COLUMN -> hotSpot.count();
            // null, an empty cell, without a count
            case COMMITS_COLUMN -> frequency.commitsOf(hotSpot);
            case PRIORITY_COLUMN -> frequency.priorityOf(hotSpot);
            case SMELLS_COLUMN -> row.isChild() ? SmellTexts.names(hotSpot.smells()) : SmellTexts.names(group);
            case EXPLANATION_COLUMN -> row.isChild()
                    ? methodExplanations.get(row.group()).get(row.method()) : groupExplanations.get(row.group());
            default -> HotSpotTexts.change(hotSpot.change());   // CHANGE_COLUMN
        };
    }
}
