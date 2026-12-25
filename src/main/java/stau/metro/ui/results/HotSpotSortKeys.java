package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;

import javax.swing.RowSorter;
import javax.swing.SortOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/// The sort of the Summary's table. The model sorts its own rows, so a view row is a model row: this sorter only
/// turns the clicks on the header into sort keys, which the header reads to draw its arrow. Without keys the rows are
/// in the initial order, the worst first.
final class HotSpotSortKeys extends RowSorter<HotSpotTableModel> {

    private static final int MAX_SORT_KEYS = 3;
    private static final String ASCENDING = "asc";
    private static final String DESCENDING = "desc";

    private final HotSpotTableModel model;
    private final Consumer<List<SortKey>> sort;

    /** @param sort sorts the rows of the model by the keys; the table gives one that keeps the selected row */
    HotSpotSortKeys(@NotNull HotSpotTableModel model, @NotNull Consumer<List<SortKey>> sort) {
        this.model = model;
        this.sort = sort;
    }

    @Override
    public HotSpotTableModel getModel() {
        return model;
    }

    /**
     * The first click on a column makes it the first key, in its {@link #firstOrder}, keeping the other keys up to
     * three; the second one inverts it, and the third one takes every key away, back to the initial order.
     */
    @Override
    public void toggleSortOrder(int column) {
        final List<? extends SortKey> keys = getSortKeys();
        final List<SortKey> sorted = new ArrayList<>(MAX_SORT_KEYS);
        if (isFirstKey(column)) {
            if (!nextClickClears(column)) {
                sorted.add(new SortKey(column, opposite(keys.get(0).getSortOrder())));
                sorted.addAll(keys.subList(1, keys.size()));
            }
        } else {
            sorted.add(new SortKey(column, firstOrder(column)));
            keys.stream().filter(key -> key.getColumn() != column).limit(MAX_SORT_KEYS - 1).forEach(sorted::add);
        }
        setSortKeys(sorted);
    }

    /** @return whether the rows are sorted by the column inverted, so that the next click goes to the initial order */
    boolean nextClickClears(int column) {
        return isFirstKey(column) && getSortKeys().get(0).getSortOrder() != firstOrder(column);
    }

    private boolean isFirstKey(int column) {
        final List<? extends SortKey> keys = getSortKeys();
        return !keys.isEmpty() && keys.get(0).getColumn() == column;
    }

    // The worst first where a number or the severity says it: the errors, the largest Excess, Commits or Priority, the
    // most metrics beyond a threshold or the most Smells. Any other column, ascending
    private static SortOrder firstOrder(int column) {
        return switch (column) {
            case HotSpotTableModel.SEVERITY_COLUMN, HotSpotTableModel.EXCESS_COLUMN, HotSpotTableModel.COMMITS_COLUMN,
                 HotSpotTableModel.PRIORITY_COLUMN, HotSpotTableModel.COUNT_COLUMN, HotSpotTableModel.SMELLS_COLUMN ->
                    SortOrder.DESCENDING;
            default -> SortOrder.ASCENDING;
        };
    }

    private static SortOrder opposite(SortOrder order) {
        return order == SortOrder.ASCENDING ? SortOrder.DESCENDING : SortOrder.ASCENDING;
    }

    /** @return the keys as the settings save them: "priority:desc,element:asc"; empty for the initial order */
    static @NotNull String format(@NotNull List<? extends SortKey> keys) {
        return keys.stream().filter(key -> key.getSortOrder() != SortOrder.UNSORTED)
                .map(key -> HotSpotTableModel.columnId(key.getColumn()) + ':'
                        + (key.getSortOrder() == SortOrder.DESCENDING ? DESCENDING : ASCENDING))
                .collect(Collectors.joining(","));
    }

    /** @return the keys that {@link #format} wrote; what it did not write, as in a file edited by hand, is left out */
    static @NotNull List<SortKey> parse(@NotNull String saved) {
        final List<SortKey> keys = new ArrayList<>(MAX_SORT_KEYS);
        for (String key : saved.split(",")) {
            final int colon = Math.max(key.indexOf(':'), 0);
            final int column = HotSpotTableModel.columnOf(key.substring(0, colon));
            final SortOrder order = switch (key.substring(colon)) {
                case ":" + ASCENDING -> SortOrder.ASCENDING;
                case ":" + DESCENDING -> SortOrder.DESCENDING;
                default -> SortOrder.UNSORTED;
            };
            if (column >= 0 && order != SortOrder.UNSORTED && keys.size() < MAX_SORT_KEYS
                    && keys.stream().noneMatch(other -> other.getColumn() == column)) {
                keys.add(new SortKey(column, order));
            }
        }
        return List.copyOf(keys);
    }

    @Override
    public int convertRowIndexToModel(int index) {
        return index;
    }

    @Override
    public int convertRowIndexToView(int index) {
        return index;
    }

    @Override
    public void setSortKeys(List<? extends SortKey> keys) {
        final List<SortKey> sortKeys = keys == null ? List.of() : List.copyOf(keys);
        if (sortKeys.equals(model.sortKeys())) {
            return;
        }
        sort.accept(sortKeys);
        fireSortOrderChanged();
    }

    @Override
    public List<? extends SortKey> getSortKeys() {
        return model.sortKeys();
    }

    @Override
    public int getViewRowCount() {
        return model.getRowCount();
    }

    @Override
    public int getModelRowCount() {
        return model.getRowCount();
    }

    // The model sorts its rows whenever they change: nothing to do here

    @Override
    public void modelStructureChanged() {
    }

    @Override
    public void allRowsChanged() {
    }

    @Override
    public void rowsInserted(int firstRow, int endRow) {
    }

    @Override
    public void rowsDeleted(int firstRow, int endRow) {
    }

    @Override
    public void rowsUpdated(int firstRow, int endRow) {
    }

    @Override
    public void rowsUpdated(int firstRow, int endRow, int column) {
    }
}
