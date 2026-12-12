package stau.metro.ui.results;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.Pair;
import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.concurrency.CancellablePromise;
import stau.metro.catalog.Direction;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.core.Metric;
import stau.metro.core.MetricAbbreviationComparator;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.Crossing;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.ElementNames;
import stau.metro.run.MetricsResult;
import stau.metro.settings.MetricTableSpecification;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.ThresholdResolver;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.function.Predicate;

/// The table of one level of results: a column for the element and one for each metric, and a row for each measured
/// object, nothing else. When there are several, their Total and Average are offered for the footer of the table by
/// [#hasSummaryRows()] and [#getSummaryValueAt]. The rows may be only some of the elements of the run, as with "only
/// warnings"; the Total and the Average are always those of the whole run of the level, its scope (see
/// [#getScopeResults()]). With a snapshot, the values of the metrics are (current, snapshot)
/// pairs and the rows are those of either run. The model sorts its own rows, so a view row is a model row.
///
/// The order of the columns is the saved one, completed with the columns it lacks, by abbreviation. The metric columns
/// the saved layout hides are not columns of the model; they stay in [#getMetricInstances()], for the column selector
/// and the thresholds, and in the order and the sort the rows have.
///
/// The saved layout is that of the profile, shared by every view of it. The model knows which columns it hides by the
/// columns it has, not by the saved layout, which another view may have changed; when it changes the layout it tells
/// the others on [TableLayoutListener#TOPIC], and they take it with [#layoutChangedElsewhere()].
///
/// A name filter ([#setNameFilter]) keeps only the rows whose element text matches it, in the order the rows are in. It
/// is a view of the rows: the Total and the Average, and the results, are those of the whole run, as with "only
/// warnings".
///
/// The rows sort by the saved sort column; without one that is still a column, they are in the default order, worst
/// first: by the worst severity of their current values (error, warning, then none), the largest excess over a
/// threshold, the number of metrics beyond one, and the name.
///
/// The rows of a large run take a while to sort, so [MetricsDisplay] works them out off the EDT with [#rows] and gives
/// them to the model in the EDT with [#show]; the columns, which are few, are made there. A change of the sort or of
/// the name filter of a large table is worked out off the EDT too, by the [RowsWorker] the display gives the model;
/// until it is ready the table shows the rows of before, and the header the sort asked for (see [#ROWS_OFF_EDT]).
class MetricTableModel extends AbstractTableModel implements MetricRows {

    @NonNls
    private static final String ELEMENT_ID = "@element";
    /** {@link #getSortColumn()} when the rows are in the default order */
    static final int NO_SORT_COLUMN = -1;
    /// The rows of a table with at least this many elements are sorted and filtered off the EDT when the model has a
    /// [RowsWorker]. Fewer take a few milliseconds, less than a frame, so they are sorted and filtered at once, in the
    /// EDT: whoever changes the sort or the filter of a small table, a test too, reads its rows right after.
    static final int ROWS_OFF_EDT = 2_000;

    private final MetricLevel level;
    private final MetricTableSpecification tableSpecification;
    private MetricsProfile profile;
    private MetricsResult results;
    private @Nullable MetricsResult snapshotResults = null;
    // The whole run of the level, and the whole snapshot, when the rows above are only some of their elements; null
    // when the rows are all of them
    private @Nullable MetricsResult scopeResults = null;
    private @Nullable MetricsResult snapshotScopeResults = null;
    // The number of elements of the whole run and the whole snapshot, worked out when the model is given them, not
    // when its footer asks for it, which it does on every paint; only meaningful while there is a scope or a snapshot
    private int scopeCount = 0;
    // the ids of the columns, in order, and the metric instance of each metric column (null for the element)
    private List<String> columnIds = List.of();
    private List<@Nullable MetricInstance> instances = List.of();
    // Every row of the results, in order, and those of them that match the name filter; never changed in place, so
    // that the rows being worked out off the EDT can read them
    private List<String> allRows = List.of();
    private List<String> rows = List.of();
    // The name filter asked for; the rows above may still be those of another while they are worked out off the EDT
    private String nameFilter = "";
    // The sort allRows are in, null when they are in none, and the name filter rows were left by
    private @Nullable Sort rowsSort = null;
    private String rowsFilter = "";
    // What works the rows of a large table out off the EDT, null to work them out at once, and who hears that it starts
    // or stops waiting for them
    private @Nullable RowsWorker worker = null;
    private Runnable workingChanged = () -> {
    };
    // The rows being worked out off the EDT, null when the table waits for none; only those asked for last are shown
    private @Nullable CancellablePromise<?> working = null;
    private int rowRequests = 0;
    // The metrics of the results that the profile has, in the order of the columns, whether they are shown or not
    private List<MetricInstance> available = List.of();
    // The ids of the metrics above whose column the model does not have, as the layout hid them when it was last read
    private Set<String> hiddenIds = Set.of();
    private ElementIcons icons;
    private @Nullable ElementIcons snapshotIcons = null;
    private int sortColumn = NO_SORT_COLUMN;
    private boolean ascending = true;

    MetricTableModel(@NotNull MetricsResult results, @NotNull MetricLevel level,
                     @NotNull MetricTableSpecification tableSpecification, @NotNull MetricsProfile profile) {
        this(results, null, level, tableSpecification, profile);
    }

    /**
     * @param scopeResults the whole run of the level when {@code results} are only some of its elements, or null
     */
    MetricTableModel(@NotNull MetricsResult results, @Nullable MetricsResult scopeResults,
                     @NotNull MetricLevel level, @NotNull MetricTableSpecification tableSpecification,
                     @NotNull MetricsProfile profile) {
        this.results = results;
        this.scopeResults = scopeResults;
        this.level = level;
        this.tableSpecification = tableSpecification;
        this.profile = profile;
        this.icons = new ElementIcons(results, level);
        countScope();
        rebuild();
    }

    /// How the rows of a table are sorted: by the column of an id, or worst first when the id is null
    record Sort(@Nullable String columnId, boolean ascending) {
        static final Sort WORST_FIRST = new Sort(null, true);

        /// @return the sort a table specification asks for, read in the EDT for a sort off it; worst first when it sorts
        ///         by a column that is hidden
        static @NotNull Sort of(@NotNull MetricTableSpecification specification) {
            final String id = specification.getSortColumnId();
            return id == null || specification.getHiddenColumns().contains(id)
                    ? WORST_FIRST : new Sort(id, specification.isAscending());
        }
    }

    /// The rows of a table worked out by [#rows], in any thread: the results and the snapshot results shown, and
    /// their elements in the order of a sort.
    ///
    /// @param scopeResults         the whole run of the level when the results are only some of its elements, or null
    /// @param snapshotScopeResults the whole snapshot of the level when its results are only some of its elements, or null
    /// @param sort                 the sort the elements are in: worst first when the one asked for is not a column
    /// @param scopeCount           the elements of the whole run and the whole snapshot, counted off the EDT
    record Rows(@NotNull MetricsResult results, @Nullable MetricsResult snapshotResults,
                @Nullable MetricsResult scopeResults, @Nullable MetricsResult snapshotScopeResults,
                @NotNull List<String> order, @NotNull Sort sort, int scopeCount) {
    }

    /// A model with rows worked out by [#rows]; it sorts them again only if its specification asks for another sort.
    MetricTableModel(@NotNull Rows rows, @NotNull MetricLevel level,
                     @NotNull MetricTableSpecification tableSpecification, @NotNull MetricsProfile profile) {
        this.level = level;
        this.tableSpecification = tableSpecification;
        this.profile = profile;
        this.results = rows.results();
        this.icons = new ElementIcons(results, level);
        take(rows);
    }

    /// Works out, in any thread, the rows that a model with these results and this sort has.
    ///
    /// @param scopeResults         the whole run of the level when the results are only some of its elements, or null
    /// @param snapshotScopeResults the whole snapshot of the level when its results are only some of its elements, or null
    /// @param profile              what the metrics are shown with; nothing may change it meanwhile
    static @NotNull Rows rows(@NotNull MetricsResult results, @Nullable MetricsResult snapshotResults,
                              @Nullable MetricsResult scopeResults, @Nullable MetricsResult snapshotScopeResults,
                              @NotNull MetricsProfile profile, @NotNull Sort sort) {
        final List<MetricInstance> shown = new ArrayList<>();
        for (Metric metric : metricsOf(results, snapshotResults)) {
            final MetricInstance instance = profile.getMetricInstance(metric);
            if (instance != null) {
                shown.add(instance);
            }
        }
        final String id = sort.columnId();
        final boolean isColumn = ELEMENT_ID.equals(id)
                || shown.stream().anyMatch(instance -> instance.getMetric().getId().equals(id));
        final Sort applied = isColumn ? sort : Sort.WORST_FIRST;
        final List<String> order = Ordering.of(applied, shown).sorted(elementsOf(results, snapshotResults), results);
        final int scopeCount = scopeResults == null && snapshotScopeResults == null ? 0
                : countScopeElements(scopeResults != null ? scopeResults : results,
                snapshotScopeResults != null ? snapshotScopeResults : snapshotResults);
        return new Rows(results, snapshotResults, scopeResults, snapshotScopeResults, order, applied, scopeCount);
    }

    /// Works the rows of a large table out off the EDT, as [MetricsDisplay] works out its updates.
    interface RowsWorker {
        /// Runs the work off the EDT and then, in the EDT, what it returns. If it does not finish (cancelled, the
        /// project closed, a bug), runs `failed` in the EDT instead. Either may come after it was cancelled: the model
        /// ignores rows it no longer waits for.
        ///
        /// @return what cancels it
        @NotNull CancellablePromise<?> submit(@NotNull Callable<@NotNull Runnable> work, @NotNull Runnable failed);
    }

    /// Works out the rows of a large table off the EDT from now on, when the sort or the name filter changes.
    ///
    /// @param workingChanged runs in the EDT when the model starts or stops waiting for rows ([#isWorkingOutRows()])
    void workOffEdt(@NotNull RowsWorker worker, @NotNull Runnable workingChanged) {
        this.worker = worker;
        this.workingChanged = workingChanged;
    }

    /// @return whether a change of the sort or of the name filter is worked out off the EDT: the table has a worker
    ///         and at least [#ROWS_OFF_EDT] rows
    boolean worksOffEdt() {
        return worker != null && allRows.size() >= ROWS_OFF_EDT;
    }

    /// @return whether the table waits for rows worked out off the EDT, showing the rows of before meanwhile
    boolean isWorkingOutRows() {
        return working != null;
    }

    /// Stops waiting for the rows being worked out off the EDT, if any: they are not shown.
    void stopWorkingOutRows() {
        if (working == null) {
            return;
        }
        working.cancel();
        working = null;
        rowRequests++;
        workingChanged.run();
    }

    /// Shows rows worked out by [#rows] with a profile. They are sorted again only if the specification asks now for
    /// another sort, for instance after a click on a header while they were worked out.
    void show(@NotNull Rows rows, @NotNull MetricsProfile profile) {
        this.profile = profile;
        results = rows.results();
        icons = new ElementIcons(results, level);
        take(rows);
        fireTableStructureChanged();
    }

    private void take(Rows computed) {
        snapshotResults = computed.snapshotResults();
        scopeResults = computed.scopeResults();
        snapshotScopeResults = computed.snapshotScopeResults();
        scopeCount = computed.scopeCount();
        snapshotIcons = snapshotResults == null ? null : new ElementIcons(snapshotResults, level);
        rebuildColumns();
        if (currentSort().equals(computed.sort())) {
            allRows = computed.order();
            rowsSort = computed.sort();
        } else {
            allRows = elementsOf(results, snapshotResults);
            rowsSort = null;
        }
        updateRowsNow();
    }

    /// Keeps only the rows whose element text matches the text: a part of it, in any case, or the initials of its
    /// camel humps as the platform matches them. The sort of the rows stays as it is. Nothing is filtered by an empty
    /// text. A large table filters off the EDT ([#worksOffEdt()]).
    void setNameFilter(@NotNull String text) {
        final String trimmed = text.trim();
        if (trimmed.equals(nameFilter)) {
            return;
        }
        nameFilter = trimmed;
        rowsChanged();
    }

    /// Filters by the text as [#setNameFilter] does, but at once, in the EDT, also a large table: the rows still being
    /// worked out off it are dropped, and the sort asked for is applied too. For a row that must be shown now, where
    /// the rows of the table are.
    void setNameFilterNow(@NotNull String text) {
        nameFilter = text.trim();
        if (working != null || !nameFilter.equals(rowsFilter) || !currentSort().equals(rowsSort)) {
            updateRowsNow();
            fireTableDataChanged();
        }
    }

    /// @return whether the element is a row of the results that the name filter of the rows shown leaves out
    boolean isHiddenByNameFilter(@NotNull String element) {
        return !rowsFilter.isEmpty() && !rows.contains(element) && allRows.contains(element);
    }

    @NotNull String getNameFilter() {
        return nameFilter;
    }

    // The sort or the name filter changed: the rows follow, off the EDT for a large table
    private void rowsChanged() {
        if (worksOffEdt()) {
            workOutRowsOffEdt();
        } else {
            updateRowsNow();
            fireTableDataChanged();
        }
    }

    // The rows of the sort and the name filter asked for, worked out in the EDT; those being worked out off it are
    // dropped. The sort and the thresholds are read here, in the EDT, whatever thread sorts.
    private void updateRowsNow() {
        stopWorkingOutRows();
        final Sort sort = currentSort();
        takeRows(rowsOf(allRows, sort, sort.equals(rowsSort) ? null : Ordering.of(sort, available), nameFilter, level,
                results, snapshotResults));
    }

    // The same, worked out off the EDT by the worker; the table shows the rows of before until they are ready. Only
    // the request made last is shown: a newer one, or new rows given in the EDT meanwhile, leave this one out.
    private void workOutRowsOffEdt() {
        final RowsWorker rowsWorker = Objects.requireNonNull(worker);
        final boolean wasWorking = working != null;
        if (working != null) {
            working.cancel();
        }
        final int request = ++rowRequests;
        final Sort sort = currentSort();
        // Taken in the EDT: the lists are never changed in place and the results not at all once shown
        final List<String> elements = allRows;
        final @Nullable Ordering ordering = sort.equals(rowsSort) ? null : Ordering.of(sort, available);
        final String filter = nameFilter;
        final MetricsResult shownResults = results;
        final @Nullable MetricsResult shownSnapshot = snapshotResults;
        working = rowsWorker.submit(() -> {
            final ShownRows shown = rowsOf(elements, sort, ordering, filter, level, shownResults, shownSnapshot);
            return () -> {
                if (request == rowRequests) {
                    working = null;
                    takeRows(shown);
                    fireTableDataChanged();
                    workingChanged.run();
                }
            };
        }, () -> {
            if (request == rowRequests) {
                working = null;
                workingChanged.run();
            }
        });
        if (!wasWorking) {
            workingChanged.run();
        }
    }

    // The rows of a sort and a name filter: every element in the order, and those the filter leaves
    private record ShownRows(@NotNull List<String> all, @NotNull Sort sort, @NotNull List<String> shown,
                             @NotNull String filter) {
    }

    private void takeRows(ShownRows shown) {
        allRows = shown.all();
        rowsSort = shown.sort();
        rows = shown.shown();
        rowsFilter = shown.filter();
    }

    /// Works out, in any thread, the rows of a sort and a name filter.
    ///
    /// @param elements the elements, in the order they are in
    /// @param ordering what puts them in the sort, or null if they are in it already
    private static ShownRows rowsOf(List<String> elements, Sort sort, @Nullable Ordering ordering, String filter,
                                    MetricLevel level, MetricsResult results, @Nullable MetricsResult snapshot) {
        final List<String> all = ordering == null ? elements : ordering.sorted(elements, results);
        if (filter.isEmpty()) {
            return new ShownRows(all, sort, all, filter);
        }
        final Predicate<String> matches = NameFilter.of(filter);
        final List<String> matching = new ArrayList<>();
        for (String key : all) {
            ProgressManager.checkCanceled();
            if (matches.test(ElementNames.of(level, results, snapshot, key))) {
                matching.add(key);
            }
        }
        return new ShownRows(all, sort, List.copyOf(matching), filter);
    }

    /// @return whether the model has no column for the metric of an id, one of the results, because the layout hides it
    boolean isColumnHidden(@NotNull String id) {
        return hiddenIds.contains(id);
    }

    /// Hides or shows the column of a metric and saves it in the layout of the table. The element column is always
    /// shown. If the rows were sorted by a column that is now hidden they go back to the default order, and sort by
    /// it again when it is shown.
    void setColumnHidden(@NotNull String id, boolean hidden) {
        if (ELEMENT_ID.equals(id) || isColumnHidden(id) == hidden) {
            return;
        }
        // The saved layout may already say so, changed by another view: it is changed only where it does not
        final List<String> hiddenColumns = new ArrayList<>(tableSpecification.getHiddenColumns());
        if (hidden && !hiddenColumns.contains(id)) {
            hiddenColumns.add(id);
        } else if (!hidden) {
            hiddenColumns.removeIf(id::equals);
        }
        tableSpecification.setHiddenColumns(hiddenColumns);
        columnsChanged();
        publishLayoutChange(tableSpecification, this);
    }

    /// Forgets what the layout of the table saves: the sort, the order and the widths of the columns, and the hidden
    /// ones. The name filter is not part of it.
    void resetLayout() {
        tableSpecification.reset();
        columnsChanged();
        publishLayoutChange(tableSpecification, this);
    }

    /// @return whether the model shows the layout, the one of its level for its profile
    boolean usesLayout(@NotNull MetricTableSpecification layout) {
        return tableSpecification == layout;
    }

    /// Another view changed the layout the model shows: the table gets its columns again, which it hides, in which
    /// order and how wide. The rows keep the sort the table has, unless it was by a column that is now hidden; they
    /// go back to the default order then.
    void layoutChangedElsewhere() {
        final Sort before = currentSort();
        rebuildColumns();
        final int column = before.columnId() == null ? -1 : columnIds.indexOf(before.columnId());
        sortColumn = column >= 0 ? column : NO_SORT_COLUMN;
        ascending = column < 0 || before.ascending();
        if (!currentSort().equals(before)) {
            updateRowsNow();
        }
        fireTableStructureChanged();
    }

    /// Tells the views of the same profile that a table changed its layout, so that they show it too.
    ///
    /// @param source the model of the table that changed it, which already shows it
    static void publishLayoutChange(@NotNull MetricTableSpecification layout, @NotNull MetricTableModel source) {
        ApplicationManager.getApplication().getMessageBus().syncPublisher(TableLayoutListener.TOPIC)
                .layoutChanged(layout, source);
    }

    // The saved layout changed: the table gets its columns again, and the rows are sorted again if the sort changed
    private void columnsChanged() {
        final Sort before = currentSort();
        rebuildColumns();
        if (!currentSort().equals(before)) {
            updateRowsNow();
        }
        fireTableStructureChanged();
    }

    private Sort currentSort() {
        return sortColumn == NO_SORT_COLUMN ? Sort.WORST_FIRST : new Sort(getColumnId(sortColumn), ascending);
    }

    /// Sorts the rows by a column, off the EDT for a large table ([#worksOffEdt()]); the sort asked for is the one of
    /// [#getSortColumn()] and [#isAscending()] at once, for the header.
    public void changeSort(int column, boolean ascending) {
        sortColumn = column;
        this.ascending = ascending;
        tableSpecification.setSort(column, getColumnId(column), ascending);
        rowsChanged();
    }

    /** Forgets the sort column: the rows go back to the default order, worst first, as {@link #changeSort} sorts. */
    void sortWorstFirst() {
        sortColumn = NO_SORT_COLUMN;
        ascending = true;
        tableSpecification.setSort(0, null, true);
        rowsChanged();
    }

    @Override
    public int getColumnCount() {
        return columnIds.size();
    }

    @Override
    public String getColumnName(int column) {
        return isElementColumn(column) ? LevelNames.shortName(level) : instances.get(column).getMetric().getAbbreviation();
    }

    @NotNull
    public String getColumnId(int column) {
        return columnIds.get(column);
    }

    public boolean isElementColumn(int column) {
        return ELEMENT_ID.equals(columnIds.get(column));
    }

    /** @return whether the id names the element column or a metric of the profile, shown or not */
    boolean isKnownColumn(@NotNull String id) {
        return ELEMENT_ID.equals(id) || profile.getMetricInstance(id) != null;
    }

    public int getElementColumn() {
        return columnIds.indexOf(ELEMENT_ID);
    }

    @Nullable
    String getMeasuredObjectAtRow(int row) {
        return row >= 0 && row < rows.size() ? rows.get(row) : null;
    }

    /// @return whether the results have any element, whatever the name filter leaves of them: a tab with no rows is
    ///         taken out of the results, and one whose filter leaves none must stay, with its field
    boolean hasRows() {
        return !allRows.isEmpty();
    }

    /// @return the rows of the table that the name filter leaves
    int getElementRowCount() {
        return rows.size();
    }

    /**
     * @return whether there are a Total and an Average: with rows shown, and more than one element in the whole run
     */
    boolean hasSummaryRows() {
        return !rows.isEmpty() && scopeElementCount() > 1;
    }

    // The elements of the whole run and of the whole snapshot, if any
    private int scopeElementCount() {
        return scopeResults == null && snapshotScopeResults == null ? allRows.size() : scopeCount;
    }

    // Counts them again, for results given in the EDT, which sorts its rows at once as well
    private void countScope() {
        scopeCount = scopeResults == null && snapshotScopeResults == null ? 0
                : countScopeElements(getScopeResults(), getSnapshotScopeResults());
    }

    private static int countScopeElements(@NotNull MetricsResult scope, @Nullable MetricsResult snapshotScope) {
        final Set<String> keys = new HashSet<>(Arrays.asList(scope.getMeasuredObjects()));
        if (snapshotScope != null) {
            keys.addAll(Arrays.asList(snapshotScope.getMeasuredObjects()));
        }
        return keys.size();
    }

    int getRowOfMeasuredObject(@NotNull String measuredObject) {
        return rows.indexOf(measuredObject);
    }

    @Override
    @Nullable
    public Icon getElementIcon(int row) {
        final String measured = getMeasuredObjectAtRow(row);
        if (measured == null) {
            return null;
        }
        final Icon icon = icons.of(measured);
        return icon != null || snapshotIcons == null ? icon : snapshotIcons.of(measured);
    }

    @Override
    public String getElementText(int row, String value) {
        return ElementNames.of(level, results, snapshotResults, value);
    }

    public MetricInstance getMetricForColumn(int column) {
        return instances.get(column);
    }

    /// @return the metrics of the table, in the order of the columns, also those whose column is hidden
    public MetricInstance[] getMetricInstances() {
        return available.toArray(MetricInstance[]::new);
    }

    /** @return the results of the rows shown */
    public MetricsResult getResults() {
        return results;
    }

    /**
     * @return the results of the whole run of the level, which the rows shown may be only part of: what the Total and
     * the Average are calculated on, and the range of values of a metric
     */
    @NotNull MetricsResult getScopeResults() {
        return scopeResults != null ? scopeResults : results;
    }

    private @Nullable MetricsResult getSnapshotScopeResults() {
        return snapshotScopeResults != null ? snapshotScopeResults : snapshotResults;
    }

    public void setResults(MetricsResult newResults) {
        results = newResults;
        scopeResults = null;
        icons = new ElementIcons(newResults, level);
        countScope();
        refresh();
    }

    @Override
    public int getRowCount() {
        return rows.size();
    }

    public int getSortColumn() {
        return sortColumn;
    }

    /** @return whether the first sort by a column is ascending: the names, and the metrics whose higher values are better */
    boolean sortsAscendingFirst(int column) {
        if (isElementColumn(column)) {
            return true;
        }
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(instances.get(column).getMetric());
        return concept != null && concept.direction() == Direction.HIGHER_IS_BETTER;
    }

    @Override
    @Nullable
    public Object getValueAt(int rowIndex, int columnIndex) {
        final boolean element = isElementColumn(columnIndex);
        final String measured = rows.get(rowIndex);
        if (element) {
            return measured;
        }
        final Metric metric = instances.get(columnIndex).getMetric();
        final Double current = results.getValueForMetric(metric, measured);
        return snapshotResults == null ? current
                : Pair.create(current, snapshotResults.getValueForMetric(metric, measured));
    }

    /**
     * @return the cell of the Total row, or of the Average row, in a column: its name in the element column;
     * otherwise the value, a (current, snapshot) pair with a snapshot
     */
    @Nullable Object getSummaryValueAt(int column, boolean total) {
        if (isElementColumn(column)) {
            return MetroBundle.message(total ? "ui.table.row-total" : "ui.table.row-mean");
        }
        final Metric metric = instances.get(column).getMetric();
        final MetricsResult scope = getScopeResults();
        final Double current = total ? scope.getTotalForMetric(metric) : scope.getAverageForMetric(metric);
        final MetricsResult snapshotScope = getSnapshotScopeResults();
        if (snapshotScope == null) {
            return current;
        }
        return Pair.create(current,
                total ? snapshotScope.getTotalForMetric(metric) : snapshotScope.getAverageForMetric(metric));
    }

    public boolean hasSnapshot() {
        return snapshotResults != null;
    }

    public boolean hasSnapshotFor(@NotNull Metric metric) {
        return hasSnapshotFor(results, snapshotResults, metric);
    }

    /**
     * @return whether a metric has values in both the results and the snapshot, so that there is a change to show
     */
    static boolean hasSnapshotFor(@NotNull MetricsResult results, @Nullable MetricsResult snapshotResults,
                                  @NotNull Metric metric) {
        return snapshotResults != null && hasValues(results, metric) && hasValues(snapshotResults, metric);
    }

    /// @return the elements of the rows shown, in their order now, whatever the table shows later: while the rows of
    ///         another sort or name filter are worked out off the EDT, those of before, which the table shows
    @NotNull List<String> rowsNow() {
        return List.copyOf(rows);
    }

    /** @return the snapshot the values are compared with, or null */
    @Nullable MetricsResult snapshotResults() {
        return snapshotResults;
    }

    @NotNull MetricLevel level() {
        return level;
    }

    private static boolean hasValues(MetricsResult result, Metric metric) {
        for (String measured : result.getMeasuredObjects()) {
            if (result.getFractionForMetric(metric, measured) != null) {
                return true;
            }
        }
        return false;
    }

    public boolean isAscending() {
        return ascending;
    }

    public void setSnapshotResults(@Nullable MetricsResult newSnapshotResults) {
        snapshotResults = newSnapshotResults;
        snapshotScopeResults = null;
        snapshotIcons = newSnapshotResults == null ? null : new ElementIcons(newSnapshotResults, level);
        countScope();
        refresh();
    }

    public void setResults(MetricsResult newResults, @Nullable MetricsResult newSnapshotResults) {
        setResults(newResults, newSnapshotResults, null, null);
    }

    /**
     * Gives the rows to show and, when they are only some of the elements of the run, the whole run and the whole
     * snapshot too.
     *
     * @param newScopeResults         the whole run of the level, or null if the rows are all of it
     * @param newSnapshotScopeResults the whole snapshot of the level, or null if its rows are all of it
     */
    void setResults(@NotNull MetricsResult newResults, @Nullable MetricsResult newSnapshotResults,
                    @Nullable MetricsResult newScopeResults, @Nullable MetricsResult newSnapshotScopeResults) {
        results = newResults;
        icons = new ElementIcons(newResults, level);
        snapshotResults = newSnapshotResults;
        snapshotIcons = newSnapshotResults == null ? null : new ElementIcons(newSnapshotResults, level);
        scopeResults = newScopeResults;
        snapshotScopeResults = newSnapshotScopeResults;
        countScope();
        refresh();
    }

    // Rebuilds the columns and rows. The table creates its columns again, so that their headers, which explain the
    // metric and its thresholds in the language and the profile of now, are made again too
    private void refresh() {
        rebuild();
        fireTableStructureChanged();
    }

    private void rebuild() {
        rebuildColumns();
        allRows = elementsOf(results, snapshotResults);
        rowsSort = null;
        updateRowsNow();
    }

    // The columns, in the saved order, and the sort column, from the saved one
    private void rebuildColumns() {
        final Map<String, MetricInstance> byId = new LinkedHashMap<>();
        metricsOf(results, snapshotResults).stream().sorted(new MetricAbbreviationComparator()).forEach(metric -> {
            final MetricInstance instance = profile.getMetricInstance(metric);
            if (instance != null) {
                byId.put(metric.getId(), instance);
            }
        });
        final List<String> known = new ArrayList<>(byId.size() + 1);
        known.add(ELEMENT_ID);
        known.addAll(byId.keySet());
        final List<String> everyColumn = ColumnOrder.complete(tableSpecification.getColumnOrder(), known);
        final Set<String> hidden = new HashSet<>(tableSpecification.getHiddenColumns());
        final List<String> shown = new ArrayList<>(everyColumn.size());
        final List<@Nullable MetricInstance> shownInstances = new ArrayList<>(everyColumn.size());
        final List<MetricInstance> every = new ArrayList<>(everyColumn.size());
        final Set<String> hiddenNow = new HashSet<>();
        for (String id : everyColumn) {
            final MetricInstance instance = byId.get(id);
            if (instance != null) {
                every.add(instance);
            }
            if (instance == null || !hidden.contains(id)) {
                shown.add(id);
                shownInstances.add(instance);
            } else {
                hiddenNow.add(id);
            }
        }
        columnIds = shown;
        instances = shownInstances;
        available = every;
        hiddenIds = hiddenNow;
        resolveSort();
    }

    private static Set<Metric> metricsOf(MetricsResult results, @Nullable MetricsResult snapshotResults) {
        final Set<Metric> metrics = new LinkedHashSet<>(Arrays.asList(results.getMetrics()));
        if (snapshotResults != null) {
            metrics.addAll(Arrays.asList(snapshotResults.getMetrics()));
        }
        return metrics;
    }

    // The elements of either results, unsorted
    private static List<String> elementsOf(MetricsResult results, @Nullable MetricsResult snapshotResults) {
        final Set<String> keys = new LinkedHashSet<>(Arrays.asList(results.getMeasuredObjects()));
        if (snapshotResults != null) {
            keys.addAll(Arrays.asList(snapshotResults.getMeasuredObjects()));
        }
        return new ArrayList<>(keys);
    }

    // The saved column wins by its id; without one that is still a column, the rows are in the default order
    private void resolveSort() {
        final String id = tableSpecification.getSortColumnId();
        final int column = id == null ? -1 : columnIds.indexOf(id);
        if (column >= 0) {
            sortColumn = column;
            ascending = tableSpecification.isAscending();
        } else {
            sortColumn = NO_SORT_COLUMN;
            ascending = true;
        }
    }

    /// A sort that a column, or worst first, gives the elements, made from the metrics of the columns and the
    /// thresholds of a profile, so that it can sort in any thread: in the EDT by the model, from the profile it shows,
    /// which the EDT may change later; off it by [#rows], from a copy of the profile. Missing values go
    /// first when ascending; elements with the same value go by name, in either direction. The order of the rows does
    /// not depend on the columns that are hidden: worst first looks at every metric.
    ///
    /// @param metric     the metric of the column, or null for the element column and worst first
    /// @param withLimits for worst first, the metrics with thresholds and their limits
    private record Ordering(@NotNull Sort sort, @Nullable Metric metric,
                            @NotNull List<Pair<Metric, List<Limit>>> withLimits) {

        /// @param shown the metrics of the columns, shown or not
        static @NotNull Ordering of(@NotNull Sort sort, @NotNull List<MetricInstance> shown) {
            final String id = sort.columnId();
            if (id == null) {
                final List<Pair<Metric, List<Limit>>> withLimits = new ArrayList<>();
                for (MetricInstance instance : shown) {
                    final List<Limit> limits = ThresholdResolver.effectiveLimits(instance);
                    if (!limits.isEmpty()) {
                        withLimits.add(Pair.create(instance.getMetric(), limits));
                    }
                }
                return new Ordering(sort, null, List.copyOf(withLimits));
            }
            final Metric metric = ELEMENT_ID.equals(id) ? null : shown.stream().map(MetricInstance::getMetric)
                    .filter(candidate -> candidate.getId().equals(id)).findFirst().orElseThrow();
            return new Ordering(sort, metric, List.of());
        }

        /// @return the elements in this sort, a new list that does not change
        @NotNull List<String> sorted(@NotNull List<String> elements, @NotNull MetricsResult results) {
            final List<String> sorted = new ArrayList<>(elements);
            final Comparator<String> byName = StringUtil::naturalCompare;
            if (sort.columnId() == null) {
                sorted.sort(worstFirst(sorted, results, withLimits).thenComparing(byName));
            } else if (metric == null) {
                sorted.sort(sort.ascending() ? byName : byName.reversed());
            } else {
                Comparator<String> byValue = Comparator.comparing(row -> results.getValueForMetric(metric, row),
                        Comparator.nullsFirst(Comparator.<Double>naturalOrder()));
                if (!sort.ascending()) {
                    byValue = byValue.reversed();
                }
                sorted.sort(byValue.thenComparing(byName));
            }
            return Collections.unmodifiableList(sorted);
        }
    }

    // How bad a row is by its current values: a row only in the snapshot has none
    private record Problems(int severity, double maxExcess, int count) {
        static final Problems NONE = new Problems(0, 0, 0);
    }

    // Worst first, from the problems of each row computed once per sort
    private static Comparator<String> worstFirst(List<String> rows, MetricsResult results,
                                                 List<Pair<Metric, List<Limit>>> withLimits) {
        final Map<String, Problems> problems = new HashMap<>(rows.size());
        for (String row : rows) {
            ProgressManager.checkCanceled();
            problems.put(row, problems(results, row, withLimits));
        }
        return Comparator.<String>comparingInt(row -> problems.get(row).severity()).reversed()
                .thenComparing(Comparator.<String>comparingDouble(row -> problems.get(row).maxExcess()).reversed())
                .thenComparing(Comparator.<String>comparingInt(row -> problems.get(row).count()).reversed());
    }

    private static Problems problems(MetricsResult results, String row, List<Pair<Metric, List<Limit>>> withLimits) {
        int severity = 0;
        double maxExcess = 0;
        int count = 0;
        for (Pair<Metric, List<Limit>> metricLimits : withLimits) {
            final Double value = results.getValueForMetric(metricLimits.getFirst(), row);
            final Assessment assessment = ThresholdResolver.assess(metricLimits.getSecond(), value);
            if (assessment.severity().isProblem() && value != null) {
                final double excess = Crossing.excess(value, Objects.requireNonNull(assessment.crossed()));
                maxExcess = count == 0 ? excess : Math.max(maxExcess, excess);
                severity = Math.max(severity, assessment.severity() == Severity.ERROR ? 2 : 1);
                count++;
            }
        }
        return count == 0 ? Problems.NONE : new Problems(severity, maxExcess, count);
    }
}
