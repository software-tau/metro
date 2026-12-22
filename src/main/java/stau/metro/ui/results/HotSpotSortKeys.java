package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;

import javax.swing.RowSorter;
import javax.swing.SortOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/// The sort of the Summary's table. The model sorts its own rows, so a view row is a model row: this sorter only
/// turns the clicks on the header into sort keys, which the header reads to draw its arrow.
final class HotSpotSortKeys extends RowSorter<HotSpotTableModel> {

    private static final int MAX_SORT_KEYS = 3;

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
     * The sort of the column is inverted when it is the first key; otherwise the column becomes the first key, the
     * largest Excess, Commits or Priority or the most Smells first and any other column ascending, keeping the other
     * keys up to three.
     */
    @Override
    public void toggleSortOrder(int column) {
        final List<? extends SortKey> keys = getSortKeys();
        final List<SortKey> sorted = new ArrayList<>(MAX_SORT_KEYS);
        if (!keys.isEmpty() && keys.get(0).getColumn() == column) {
            final SortOrder order = keys.get(0).getSortOrder() == SortOrder.ASCENDING
                    ? SortOrder.DESCENDING : SortOrder.ASCENDING;
            sorted.add(new SortKey(column, order));
            sorted.addAll(keys.subList(1, keys.size()));
        } else {
            final boolean largestFirst = column == HotSpotTableModel.EXCESS_COLUMN
                    || column == HotSpotTableModel.COMMITS_COLUMN || column == HotSpotTableModel.PRIORITY_COLUMN
                    || column == HotSpotTableModel.SMELLS_COLUMN;
            sorted.add(new SortKey(column, largestFirst ? SortOrder.DESCENDING : SortOrder.ASCENDING));
            keys.stream().filter(key -> key.getColumn() != column).limit(MAX_SORT_KEYS - 1).forEach(sorted::add);
        }
        setSortKeys(sorted);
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
