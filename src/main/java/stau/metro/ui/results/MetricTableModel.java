package stau.metro.ui.results;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.ControlFlowException;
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
import stau.metro.thresholds.ThresholdResolver;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import java.util.function.Predicate;

/// The table of one level of results: a column for the element and one for each metric, and a row for each measured
/// object, nothing else. When there are several, their Total and Average are offered for the footer of the table by
/// [#hasSummaryRows()] and [#getSummaryValueAt]. The rows may be only some of the elements of the run, as with "only
/// warnings"; the Total and the Average are always those of the whole run of the level, its scope (see
/// [#getScopeResults()]). With a snapshot, the values of the metrics are (current, snapshot)
/// pairs and the rows are those of either run. The model sorts its own rows, so a view row is a model row.
///
/// The order of the columns is the saved one, completed with the columns it lacks, those with thresholds
/// first, by abbreviation. The metric columns the saved layout hides are not columns of the model; they stay in
/// [#getMetricInstances()], for the column selector and the thresholds, and in the order and the sort the rows have.
///
/// The saved layout is that of the profile, shared by every view of it. The model knows which columns it hides by the
/// columns it has, not by the saved layout, which another view may have changed; when it changes the layout it tells
/// the others on [TableLayoutListener#TOPIC], and they take it with [#layoutChangedElsewhere()].
///
/// A name filter ([#setNameFilter]) keeps only the rows whose element text matches it, in the order the rows are in. It
/// is a view of the rows: the Total and the Average, and the results, are those of the whole run, as with "only
/// warnings".
///
/// The rows sort by the saved sort column, until the table is sorted by another: then it keeps its own across updates,
/// whatever another view of the profile saves. Without one that is still a column, they are in the default order, worst
/// first, as the hot spots of the Summary: by the worst severity of their current values (error, warning, then none),
/// the largest excess over a threshold among the values of that severity (a share of the threshold before a plain
/// distance to one of 0), the number of metrics beyond one, and the name.
///
/// In a comparison a metric column may sort by change instead ([#sortByChange]): by how much its value worsened since
/// the snapshot, or by how much relative to the value of the snapshot, the worst first (see [SortBy]). The sort is
/// saved with the layout; without a comparison, a table sorted so is in the default order, and sorts by change again
/// when it is compared again. "Only changed rows" ([#setChangedOnly]) keeps, in a comparison, only the rows with a
/// change ([#changedElements]); like the name filter, with which it combines, it is a view of the rows, and it does
/// nothing without a comparison.
///
/// Compared with a snapshot of the files changed since a reference, the elements of the run that the snapshot does
/// not have and whose file it did not measure are not compared ([Rows#notCompared]): their cells show the value of the
/// run alone, as without a snapshot, they are no changed rows, and a sort by change puts them after the removed rows.
/// When the run or the snapshot is of changed files, no package, module, file type or project is compared either: the
/// value of one of them covers only some of its files on that side, so all of them are not compared, and one only in
/// the snapshot is no row.
///
/// The rows of a large run take a while to sort and filter, so [MetricsDisplay] works them out off the EDT with [#rows]
/// and [Rows#filtered] and gives them to the model in the EDT with [#show]; the columns, which are few, are made there.
/// A change of the sort, of the name filter or of "only changed rows" of a large table is worked out off the EDT too,
/// by the [RowsWorker] the display gives the model, and so is one asked for while the rows given were worked out, or
/// one that a change of the columns brings, as hiding the sort column; until it is ready the table shows the rows of
/// before, and the header the sort asked for (see [#ROWS_OFF_EDT]).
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
    // The sort asked for in this table, which the layout saves for the next results; another view of the profile saves
    // its own there without changing this one. The one below is it when its column is shown and it applies
    private Sort wanted;
    private int sortColumn = NO_SORT_COLUMN;
    // Whether some metric has thresholds, which the default order goes by
    private boolean someLimits = false;
    private boolean ascending = true;
    private SortBy sortBy = SortBy.VALUE;
    // The elements with a change in the comparison, worked out with the rows; empty without a snapshot
    private Set<String> changed = Set.of();
    // The elements of the results not compared with a partial snapshot, given with the rows; empty without one
    private Set<String> notCompared = Set.of();
    // Whether the footer shows the Total and the Average of the run alone, given with the rows: they are not compared
    // with those of a snapshot of only some files, nor, for an aggregate level, with those of a run of only some
    private boolean totalsNotCompared = false;
    // Of the metrics of the columns, also the hidden ones
    private Map<Metric, LongestValues> longestValues = Map.of();
    // The Total and the Average of each metric, as the footer shows them, kept as it asks for them on every paint
    private final Map<Metric, Object> totals = new HashMap<>();
    private final Map<Metric, Object> averages = new HashMap<>();
    // Whether only the changed rows are asked for, and whether the rows above were left by that filter
    private boolean changedOnly = false;
    private boolean rowsChangedOnly = false;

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
        wanted = Sort.saved(tableSpecification);
        countScope();
        rebuild();
    }

    /// What a column sorts the rows by.
    ///
    /// The change of a row is that of its value since the snapshot, taken as worse or better by the direction of the
    /// metric in the catalog, or, for a metric whose higher values are neither worse nor better there (or one the
    /// catalog does not know), by the side of its thresholds when they are all on one side
    /// ([ThresholdResolver#direction]); without that, by the size of the change, of either sign. A change sort puts
    /// first the rows that worsened most, then those that did not change, then those that improved; after them the
    /// rows with a value only now (new), then those with one only in the snapshot (removed), then those not compared
    /// ([Rows#notCompared]), then those with no value.
    /// By relative change, a change from 0 counts as infinite: one that worsens goes before every finite one, one that
    /// improves after them, and 0 to 0 is no change. Rows with the same change go by the change itself, the worst
    /// first, then by name.
    enum SortBy {
        /// By the value, ascending or descending
        VALUE(null),
        /// By how much the value worsened since the snapshot
        CHANGE("change"),
        /// By how much the value worsened since the snapshot, relative to the value of the snapshot
        RELATIVE_CHANGE("relative_change");

        private final @Nullable @NonNls String key;

        SortBy(@Nullable @NonNls String key) {
            this.key = key;
        }

        /// @return what a table specification saves for it, null for the value
        @Nullable @NonNls String key() {
            return key;
        }

        /// @return what a table specification saved; the value for anything else
        static @NotNull SortBy of(@Nullable String key) {
            for (SortBy by : values()) {
                if (by.key != null && by.key.equals(key)) {
                    return by;
                }
            }
            return VALUE;
        }
    }

    /// How the rows of a table are sorted: by the column of an id, or worst first when the id is null. A sort by change
    /// is always worst first: its `ascending` is false.
    record Sort(@Nullable String columnId, boolean ascending, @NotNull SortBy by) {
        static final Sort WORST_FIRST = new Sort(null, true);

        /// By the values of a column
        Sort(@Nullable String columnId, boolean ascending) {
            this(columnId, ascending, SortBy.VALUE);
        }

        /// @return the sort a table specification asks for, read in the EDT for a sort off it; worst first when it sorts
        ///         by a column that is hidden
        static @NotNull Sort of(@NotNull MetricTableSpecification specification) {
            return saved(specification).unlessHidden(specification);
        }

        /// @return the sort a table specification saves, also by a column that is hidden
        static @NotNull Sort saved(@NotNull MetricTableSpecification specification) {
            final String id = specification.getSortColumnId();
            if (id == null) {
                return WORST_FIRST;
            }
            final SortBy by = ELEMENT_ID.equals(id) ? SortBy.VALUE : SortBy.of(specification.getSortBy());
            return new Sort(id, by == SortBy.VALUE && specification.isAscending(), by);
        }

        /// @return this sort, or worst first when it is by a column that the specification hides
        @NotNull Sort unlessHidden(@NotNull MetricTableSpecification specification) {
            return columnId != null && specification.getHiddenColumns().contains(columnId) ? WORST_FIRST : this;
        }

        /// @return whether the rows can be in this sort: one by change needs a snapshot to compare with
        boolean appliesTo(@Nullable MetricsResult snapshotResults) {
            return by == SortBy.VALUE || snapshotResults != null;
        }
    }

    /// The rows of a table worked out by [#rows], in any thread: the results and the snapshot results shown, and
    /// their elements in the order of a sort.
    ///
    /// @param scopeResults         the whole run of the level when the results are only some of its elements, or null
    /// @param snapshotScopeResults the whole snapshot of the level when its results are only some of its elements, or null
    /// @param sort                 the sort the elements are in: worst first when the one asked for is not a column,
    ///                             or is by change without a snapshot
    /// @param scopeCount           the elements of the whole run and the whole snapshot, counted off the EDT
    /// @param changed              the elements with a change in the comparison ([#changedElements]), found off the EDT
    /// @param notCompared          the elements of the results that a snapshot of the files changed since a reference
    ///                             does not have and whose file it did not measure, so that they are not new but not
    ///                             compared, and at an aggregate level every element of the results when the run or
    ///                             the snapshot is of changed files; empty without a snapshot, or with two of every file
    /// @param totalsNotCompared    whether the footer does not compare the Total and the Average with those of the
    ///                             snapshot: with a snapshot of the files changed since a reference, whatever elements
    ///                             the results have, and at an aggregate level ([MetricLevel#isAggregate]) with a run
    ///                             of them too; false without a snapshot
    /// @param longestValues        the values of each metric of the profile with the longest texts, found off the EDT
    /// @param shown                the elements of the order that the name filter and "only changed rows" leave
    /// @param filter               the name filter they were left by, trimmed; empty for none
    /// @param changedOnly          whether "only changed rows" left them, which it does only in a comparison
    record Rows(@NotNull MetricsResult results, @Nullable MetricsResult snapshotResults,
                @Nullable MetricsResult scopeResults, @Nullable MetricsResult snapshotScopeResults,
                @NotNull List<String> order, @NotNull Sort sort, int scopeCount, @NotNull Set<String> changed,
                @NotNull Set<String> notCompared, boolean totalsNotCompared,
                @NotNull Map<Metric, LongestValues> longestValues, @NotNull List<String> shown,
                @NotNull String filter, boolean changedOnly) {

        /// Filters these rows, in any thread, as a model with this name filter and "only changed rows" shows them.
        ///
        /// @param changedOnly whether only the rows with a change are asked for; it leaves them only in a comparison
        /// @return these rows with only the elements that the name filter and "only changed rows" leave
        @NotNull Rows filtered(@NotNull MetricLevel level, @NotNull String nameFilter, boolean changedOnly) {
            final ShownRows kept = rowsOf(order, sort, null, nameFilter.trim(),
                    changedOnly && snapshotResults != null ? changed : null, level, results, snapshotResults,
                    notCompared);
            return new Rows(results, snapshotResults, scopeResults, snapshotScopeResults, order, sort, scopeCount,
                    changed, notCompared, totalsNotCompared, longestValues, kept.shown(), kept.filter(),
                    kept.changedOnly());
        }
    }

    /// A model with rows worked out by [#rows], and the name filter and "only changed rows" they were filtered by; it
    /// sorts them again, at once, only if its specification asks for another sort.
    MetricTableModel(@NotNull Rows rows, @NotNull MetricLevel level,
                     @NotNull MetricTableSpecification tableSpecification, @NotNull MetricsProfile profile) {
        this(rows, level, tableSpecification, profile, null, () -> {
        });
    }

    /// The same, with what works out its rows off the EDT from the start ([#workOffEdt]): another sort that the
    /// specification asks for now is worked out there too.
    MetricTableModel(@NotNull Rows rows, @NotNull MetricLevel level,
                     @NotNull MetricTableSpecification tableSpecification, @NotNull MetricsProfile profile,
                     @Nullable RowsWorker worker, @NotNull Runnable workingChanged) {
        this.level = level;
        this.tableSpecification = tableSpecification;
        this.profile = profile;
        this.results = rows.results();
        this.icons = new ElementIcons(results, level);
        this.worker = worker;
        this.workingChanged = workingChanged;
        nameFilter = rows.filter();
        changedOnly = rows.changedOnly();
        wanted = Sort.saved(tableSpecification);
        take(rows);
    }

    /// Works out, in any thread, the rows that a model with these results and this sort has, with no name filter nor
    /// "only changed rows" ([Rows#filtered] applies them).
    ///
    /// @param scopeResults         the whole run of the level when the results are only some of its elements, or null
    /// @param snapshotScopeResults the whole snapshot of the level when its results are only some of its elements, or null
    /// @param profile              what the metrics are shown with; nothing may change it meanwhile
    static @NotNull Rows rows(@NotNull MetricsResult results, @Nullable MetricsResult snapshotResults,
                              @Nullable MetricsResult scopeResults, @Nullable MetricsResult snapshotScopeResults,
                              @NotNull MetricsProfile profile, @NotNull Sort sort) {
        return rows(results, snapshotResults, scopeResults, snapshotScopeResults, profile, sort, Set.of(), false);
    }

    /// The same, in a comparison where the run or the snapshot is of the files changed since a reference.
    ///
    /// @param notCompared       the elements of the results not compared with the snapshot ([Rows#notCompared]);
    ///                          ignored without a snapshot
    /// @param totalsNotCompared whether the footer does not compare the Total and the Average with those of the
    ///                          snapshot ([Rows#totalsNotCompared]); ignored without a snapshot
    static @NotNull Rows rows(@NotNull MetricsResult results, @Nullable MetricsResult snapshotResults,
                              @Nullable MetricsResult scopeResults, @Nullable MetricsResult snapshotScopeResults,
                              @NotNull MetricsProfile profile, @NotNull Sort sort, @NotNull Set<String> notCompared,
                              boolean totalsNotCompared) {
        final Set<String> uncompared = snapshotResults == null ? Set.of() : notCompared;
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
        final Sort applied = isColumn && sort.appliesTo(snapshotResults) ? sort : Sort.WORST_FIRST;
        final List<String> elements = elementsOf(results, snapshotResults);
        final List<String> order = Ordering.of(applied, shown)
                .sorted(elements, results, snapshotResults, uncompared);
        final int scopeCount = scopeResults == null && snapshotScopeResults == null ? 0
                : countScopeElements(scopeResults != null ? scopeResults : results,
                snapshotScopeResults != null ? snapshotScopeResults : snapshotResults);
        return new Rows(results, snapshotResults, scopeResults, snapshotScopeResults, order, applied, scopeCount,
                changedElements(results, snapshotResults, profile, uncompared), uncompared,
                snapshotResults != null && totalsNotCompared, LongestValues.of(
                shown.stream().map(MetricInstance::getMetric).toList(), elements, results, snapshotResults, uncompared),
                order, "", false);
    }

    /// Works out, in any thread, the elements with a change in a comparison: those in only one of the results, and
    /// those with another value of a metric of the profile in each. A metric with values in only one of the results,
    /// as one turned on since the snapshot, is left out: it would make every row a change.
    ///
    /// @return the elements, none without a snapshot
    static @NotNull Set<String> changedElements(@NotNull MetricsResult results, @Nullable MetricsResult snapshotResults,
                                                @NotNull MetricsProfile profile) {
        return changedElements(results, snapshotResults, profile, Set.of());
    }

    /// The same, leaving out the elements not compared with a partial snapshot ([Rows#notCompared]), which are not new.
    static @NotNull Set<String> changedElements(@NotNull MetricsResult results, @Nullable MetricsResult snapshotResults,
                                                @NotNull MetricsProfile profile, @NotNull Set<String> notCompared) {
        if (snapshotResults == null) {
            return Set.of();
        }
        final List<Metric> compared = new ArrayList<>();
        for (Metric metric : metricsOf(results, snapshotResults)) {
            if (profile.getMetricInstance(metric) != null && hasSnapshotFor(results, snapshotResults, metric)) {
                compared.add(metric);
            }
        }
        final Set<String> current = new HashSet<>(Arrays.asList(results.getMeasuredObjects()));
        final Set<String> previous = new HashSet<>(Arrays.asList(snapshotResults.getMeasuredObjects()));
        final Set<String> changed = new HashSet<>();
        for (String element : elementsOf(results, snapshotResults)) {
            ProgressManager.checkCanceled();
            if (notCompared.contains(element)) {
                continue;
            }
            if (current.contains(element) != previous.contains(element)) {
                changed.add(element);
                continue;
            }
            for (Metric metric : compared) {
                if (!Objects.equals(results.getValueForMetric(metric, element),
                        snapshotResults.getValueForMetric(metric, element))) {
                    changed.add(element);
                    break;
                }
            }
        }
        return Collections.unmodifiableSet(changed);
    }

    /// Works the rows of a large table out off the EDT, as [MetricsDisplay] works out its updates.
    interface RowsWorker {
        /// Runs the work off the EDT and then, in the EDT, what it returns. If it does not finish, runs `failed` in the
        /// EDT instead, with what stopped it: a [CancellationException] or a [ControlFlowException] when it was
        /// cancelled (by the model, or as the view or the project closed), anything else for a bug. Either may come
        /// after the model cancelled it: the model ignores rows it no longer waits for.
        ///
        /// @return what cancels it
        @NotNull CancellablePromise<?> submit(@NotNull Callable<@NotNull Runnable> work,
                                              @NotNull Consumer<@NotNull Throwable> failed);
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

    /// Shows rows worked out by [#rows] and [Rows#filtered] with a profile. If the sort, the name filter or "only
    /// changed rows" asked for now are others, for instance after a click on a header or a text typed while they were
    /// worked out, those are worked out from them, off the EDT for a large table.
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
        changed = computed.changed();
        notCompared = computed.notCompared();
        totalsNotCompared = computed.totalsNotCompared();
        longestValues = computed.longestValues();
        snapshotIcons = snapshotResults == null ? null : new ElementIcons(snapshotResults, level);
        forgetSummaryValues();
        rebuildColumns();
        // Those being worked out are of the results of before
        stopWorkingOutRows();
        takeRows(new ShownRows(computed.order(), computed.sort(), computed.shown(), computed.filter(),
                computed.changedOnly()));
        if (!showsRowsAskedFor()) {
            followRowsAskedFor();
        }
    }

    /// Keeps only the rows whose element text matches the text: a part of it, in any case, or the initials of its
    /// camel humps as the platform matches them. The sort of the rows stays as it is. Nothing is filtered by an empty
    /// text. A large table filters off the EDT ([#worksOffEdt()]).
    void setNameFilter(@NotNull String text) {
        final String trimmed = text.trim();
        // The same text is asked for again if its rows were cancelled before they were shown
        if (trimmed.equals(nameFilter) && (working != null || showsRowsAskedFor())) {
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
        updateRowsNowIfAskedFor();
    }

    // The rows asked for at once, in the EDT, unless they are those shown
    private void updateRowsNowIfAskedFor() {
        if (working != null || !showsRowsAskedFor()) {
            updateRowsNow();
            fireTableDataChanged();
        }
    }

    // Whether the rows shown are those of the sort, the name filter and "only changed rows" asked for
    private boolean showsRowsAskedFor() {
        return nameFilter.equals(rowsFilter) && currentSort().equals(rowsSort)
                && appliedChangedOnly() == rowsChangedOnly;
    }

    /// @return whether the element is a row of the results that the name filter of the rows shown leaves out
    boolean isHiddenByNameFilter(@NotNull String element) {
        return !rowsFilter.isEmpty() && !rows.contains(element) && allRows.contains(element)
                && !NameFilter.of(rowsFilter).test(ElementNames.of(level, results, snapshotResults, element));
    }

    /// Keeps, in a comparison, only the rows with a change, or every row again; with the name filter, both apply. The
    /// sort of the rows stays as it is. Without a comparison it does nothing until there is one. A large table filters
    /// off the EDT ([#worksOffEdt()]).
    void setChangedOnly(boolean changedOnly) {
        if (this.changedOnly == changedOnly) {
            return;
        }
        this.changedOnly = changedOnly;
        if (snapshotResults != null) {
            rowsChanged();
        }
    }

    /// Asks for the changed rows only, or every row, as [#setChangedOnly] does, but at once, in the EDT, also a large
    /// table, as [#setNameFilterNow] does.
    void setChangedOnlyNow(boolean changedOnly) {
        this.changedOnly = changedOnly;
        updateRowsNowIfAskedFor();
    }

    boolean isChangedOnly() {
        return changedOnly;
    }

    /// @return whether the element is a row of the results that "only changed rows" leaves out of the rows shown, and
    ///         the name filter does not
    boolean isHiddenByChangedFilter(@NotNull String element) {
        return rowsChangedOnly && !rows.contains(element) && allRows.contains(element)
                && !isHiddenByNameFilter(element);
    }

    // Only the changed rows apply in a comparison
    private boolean appliedChangedOnly() {
        return changedOnly && snapshotResults != null;
    }

    @NotNull String getNameFilter() {
        return nameFilter;
    }

    // The sort or the name filter changed: the rows follow, off the EDT for a large table
    private void rowsChanged() {
        final boolean atOnce = !worksOffEdt();
        followRowsAskedFor();
        if (atOnce) {
            fireTableDataChanged();
        }
    }

    // The rows follow the sort, the name filter and "only changed rows" asked for: at once, in the EDT, for a small
    // table, which the caller then tells; off the EDT for a large one, which tells the table when they are ready, and
    // shows the rows of before meanwhile. If those are the rows asked for already, the ones being worked out are
    // dropped.
    private void followRowsAskedFor() {
        if (!worksOffEdt()) {
            updateRowsNow();
        } else if (showsRowsAskedFor()) {
            stopWorkingOutRows();
        } else {
            workOutRowsOffEdt();
        }
    }

    // The rows of the sort and the name filter asked for, worked out in the EDT; those being worked out off it are
    // dropped. The sort and the thresholds are read here, in the EDT, whatever thread sorts.
    private void updateRowsNow() {
        stopWorkingOutRows();
        final Sort sort = currentSort();
        takeRows(rowsOf(allRows, sort, sort.equals(rowsSort) ? null : Ordering.of(sort, available), nameFilter,
                appliedChangedOnly() ? changed : null, level, results, snapshotResults, notCompared));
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
        final @Nullable Set<String> changedRows = appliedChangedOnly() ? changed : null;
        final MetricsResult shownResults = results;
        final @Nullable MetricsResult shownSnapshot = snapshotResults;
        final Set<String> uncompared = notCompared;
        working = rowsWorker.submit(() -> {
            final ShownRows shown = rowsOf(elements, sort, ordering, filter, changedRows, level, shownResults,
                    shownSnapshot, uncompared);
            return () -> {
                if (request == rowRequests) {
                    working = null;
                    takeRows(shown);
                    fireTableDataChanged();
                    workingChanged.run();
                }
            };
        }, error -> {
            // Only while it waits for them: rows shown that failed afterwards, in the EDT, are not worked out again
            if (request == rowRequests && working != null) {
                working = null;
                workingChanged.run();
                if (!isCancellation(error)) {
                    // A bug: the rows asked for are worked out here instead, whatever it costs in such a rare case,
                    // so that the table shows those of the filter field and of the header
                    updateRowsNow();
                    fireTableDataChanged();
                }
            }
        });
        if (!wasWorking) {
            workingChanged.run();
        }
    }

    /// @return whether the error stopped work that was cancelled, rather than a bug
    static boolean isCancellation(@NotNull Throwable error) {
        return error instanceof CancellationException || error instanceof ControlFlowException;
    }

    // The rows of a sort, a name filter and "only changed rows": every element in the order, and those the filters
    // leave
    private record ShownRows(@NotNull List<String> all, @NotNull Sort sort, @NotNull List<String> shown,
                             @NotNull String filter, boolean changedOnly) {
    }

    private void takeRows(ShownRows shown) {
        allRows = shown.all();
        rowsSort = shown.sort();
        rows = shown.shown();
        rowsFilter = shown.filter();
        rowsChangedOnly = shown.changedOnly();
    }

    /// Works out, in any thread, the rows of a sort, a name filter and "only changed rows".
    ///
    /// @param elements the elements, in the order they are in
    /// @param ordering what puts them in the sort, or null if they are in it already
    /// @param changed     the elements with a change, to keep only those, or null to keep every element
    /// @param notCompared the elements not compared with a partial snapshot, which a sort by change puts last
    private static ShownRows rowsOf(List<String> elements, Sort sort, @Nullable Ordering ordering, String filter,
                                    @Nullable Set<String> changed, MetricLevel level, MetricsResult results,
                                    @Nullable MetricsResult snapshot, Set<String> notCompared) {
        final List<String> all =
                ordering == null ? elements : ordering.sorted(elements, results, snapshot, notCompared);
        if (filter.isEmpty() && changed == null) {
            return new ShownRows(all, sort, all, filter, false);
        }
        final @Nullable Predicate<String> matches = filter.isEmpty() ? null : NameFilter.of(filter);
        final List<String> kept = new ArrayList<>();
        for (String key : all) {
            ProgressManager.checkCanceled();
            if ((changed == null || changed.contains(key))
                    && (matches == null || matches.test(ElementNames.of(level, results, snapshot, key)))) {
                kept.add(key);
            }
        }
        return new ShownRows(all, sort, List.copyOf(kept), filter, changed != null);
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
        wanted = Sort.saved(tableSpecification);
        columnsChanged();
        publishLayoutChange(tableSpecification, this);
    }

    /// @return whether the model shows the layout, the one of its level for its profile
    boolean usesLayout(@NotNull MetricTableSpecification layout) {
        return tableSpecification == layout;
    }

    /// Another view changed the layout the model shows: the table gets its columns again, which it hides, in which
    /// order and how wide. The rows keep the sort the table has, unless it was by a column that is now hidden; they
    /// go back to the default order then, and sort by it again when it is shown.
    void layoutChangedElsewhere() {
        columnsChanged();
    }

    /// Tells the views of the same profile that a table changed its layout, so that they show it too.
    ///
    /// @param source the model of the table that changed it, which already shows it
    static void publishLayoutChange(@NotNull MetricTableSpecification layout, @NotNull MetricTableModel source) {
        ApplicationManager.getApplication().getMessageBus().syncPublisher(TableLayoutListener.TOPIC)
                .layoutChanged(layout, source);
    }

    // The saved layout changed: the table gets its columns again, and the rows are sorted again if the sort changed,
    // off the EDT for a large table
    private void columnsChanged() {
        final Sort before = currentSort();
        rebuildColumns();
        if (!currentSort().equals(before)) {
            followRowsAskedFor();
        }
        fireTableStructureChanged();
    }

    private Sort currentSort() {
        return sortColumn == NO_SORT_COLUMN ? Sort.WORST_FIRST : new Sort(getColumnId(sortColumn), ascending, sortBy);
    }

    /// @return the sort asked for in this table, whatever another view of the profile saved, for rows worked out off
    ///         the EDT ([#rows]); worst first when it is by a column that is hidden
    @NotNull Sort getSort() {
        return wanted.unlessHidden(tableSpecification);
    }

    /// Sorts the rows by the values of a column, off the EDT for a large table ([#worksOffEdt()]); the sort asked for
    /// is the one of [#getSortColumn()] and [#isAscending()] at once, for the header.
    public void changeSort(int column, boolean ascending) {
        sortColumn = column;
        this.ascending = ascending;
        sortBy = SortBy.VALUE;
        wanted = currentSort();
        tableSpecification.setSort(column, getColumnId(column), ascending);
        rowsChanged();
    }

    /// Sorts the rows by the change of the values of a metric column since the snapshot, the worst first, as
    /// [#changeSort] sorts by its values; nothing without a snapshot or on the element column.
    ///
    /// @param relative by the change relative to the value of the snapshot, rather than by the change itself
    void sortByChange(int column, boolean relative) {
        if (snapshotResults == null || isElementColumn(column)) {
            return;
        }
        sortColumn = column;
        ascending = false;
        sortBy = relative ? SortBy.RELATIVE_CHANGE : SortBy.CHANGE;
        wanted = currentSort();
        tableSpecification.setSort(column, getColumnId(column), false, sortBy.key());
        rowsChanged();
    }

    /// @return what the sort column sorts by: its values, or their change in a comparison
    @NotNull SortBy getSortBy() {
        return sortColumn == NO_SORT_COLUMN ? SortBy.VALUE : sortBy;
    }

    /** Forgets the sort column: the rows go back to the default order, worst first, as {@link #changeSort} sorts. */
    void sortWorstFirst() {
        sortColumn = NO_SORT_COLUMN;
        ascending = true;
        sortBy = SortBy.VALUE;
        wanted = currentSort();
        tableSpecification.setSort(0, null, true);
        rowsChanged();
    }

    @Override
    public int getColumnCount() {
        return columnIds.size();
    }

    @Override
    public String getColumnName(int column) {
        return isElementColumn(column) ? StringUtil.capitalize(LevelNames.shortName(level))
                : instances.get(column).getMetric().getAbbreviation();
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

    /** @return the column of an id, or -1 if the table does not show it */
    int columnOf(@NotNull String id) {
        return columnIds.indexOf(id);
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

    /// @return the rows of the table that the name filter and "only changed rows" had to choose from: those of the
    ///         results, or the ones of them that "only warnings" keeps
    int getRowCountToFilter() {
        return allRows.size();
    }

    /// @return the rows that the table would have without any filter, "only warnings" included
    int getUnfilteredRowCount() {
        // Of the levels that a comparison does not compare, what only the snapshot has is no row
        return totalsNotCompared && level.isAggregate() ? getScopeResults().getMeasuredObjects().length
                : scopeElementCount();
    }

    /// @return the text that the rows shown were filtered by, empty for none; the one asked for, [#getNameFilter()],
    ///         may still be waiting for them
    @NotNull String getNameFilterOfRows() {
        return rowsFilter;
    }

    /// @return whether the rows shown are only the changed ones
    boolean showsOnlyChangedRows() {
        return rowsChangedOnly;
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

    /// @return the metric as the profile of the results has it, whose thresholds are those in force for them; with its
    ///         reference thresholds when the profile does not have the metric
    @NotNull MetricInstance thresholdsOf(@NotNull Metric metric) {
        final MetricInstance instance = profile.getMetricInstance(metric);
        return instance != null ? instance : new MetricInstance(metric);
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
        findChanges();
        refresh();
    }

    @Override
    public int getRowCount() {
        return rows.size();
    }

    public int getSortColumn() {
        return sortColumn;
    }

    /** @return whether the rows are in the default order and some metric has the thresholds that it goes by */
    boolean isWorstFirst() {
        return sortColumn == NO_SORT_COLUMN && someLimits;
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
        // An element not compared with a partial snapshot shows its value alone: it is not new
        return snapshotResults == null || notCompared.contains(measured) ? current
                : Pair.create(current, snapshotResults.getValueForMetric(metric, measured));
    }

    /** @return the values of the metric of a column with the longest texts */
    @NotNull LongestValues longestValues(@NotNull Metric metric) {
        return longestValues.get(metric);
    }

    /**
     * @return the cell of the Total row, or of the Average row, in a column: its name in the element column;
     * otherwise the value, a (current, snapshot) pair with a snapshot, unless the rows say the totals are not compared
     * ({@link Rows#totalsNotCompared}): the Total and the Average of only some files are no value to compare with
     */
    @Nullable Object getSummaryValueAt(int column, boolean total) {
        if (isElementColumn(column)) {
            return MetroBundle.message(total ? "ui.table.row-total" : "ui.table.row-mean");
        }
        final Metric metric = instances.get(column).getMetric();
        final Map<Metric, Object> known = total ? totals : averages;
        // a metric without a total or an average is known too, as null
        if (!known.containsKey(metric)) {
            known.put(metric, summaryValue(metric, total));
        }
        return known.get(metric);
    }

    private @Nullable Object summaryValue(Metric metric, boolean total) {
        final MetricsResult scope = getScopeResults();
        final Double current = total ? scope.getTotalForMetric(metric) : scope.getAverageForMetric(metric);
        final MetricsResult snapshotScope = getSnapshotScopeResults();
        if (snapshotScope == null || totalsNotCompared) {
            return current;
        }
        return Pair.create(current,
                total ? snapshotScope.getTotalForMetric(metric) : snapshotScope.getAverageForMetric(metric));
    }

    // The results are others: the Total and the Average are worked out again when the footer asks for them
    private void forgetSummaryValues() {
        totals.clear();
        averages.clear();
    }

    public boolean hasSnapshot() {
        return snapshotResults != null;
    }

    /// @return whether there is a change of a metric to show, which the Changes tab of the charts needs
    ///         ([#hasSnapshotFor(MetricsResult, MetricsResult, Set, Metric)])
    public boolean hasSnapshotFor(@NotNull Metric metric) {
        return hasSnapshotFor(results, snapshotResults, notCompared, metric);
    }

    /**
     * @return whether a metric has values in both the results and the snapshot, so that there is a change to show
     */
    static boolean hasSnapshotFor(@NotNull MetricsResult results, @Nullable MetricsResult snapshotResults,
                                  @NotNull Metric metric) {
        return snapshotResults != null && hasValues(results, metric) && hasValues(snapshotResults, metric);
    }

    /// The same, leaving out the elements not compared with the snapshot ([Rows#notCompared]): there is a change to
    /// show only if one element of the results that is compared has a value of the metric, or one of the snapshot
    /// that the results do not have, a removed row, has. So not at an aggregate level of a comparison with a run or a
    /// snapshot of the files changed since a reference, where none is compared, whatever elements both have.
    static boolean hasSnapshotFor(@NotNull MetricsResult results, @Nullable MetricsResult snapshotResults,
                                  @NotNull Set<String> notCompared, @NotNull Metric metric) {
        if (snapshotResults == null || !hasSnapshotFor(results, snapshotResults, metric)) {
            return false;
        }
        if (notCompared.isEmpty()) {
            return true;
        }
        for (String measured : results.getMeasuredObjects()) {
            if (!notCompared.contains(measured) && results.getFractionForMetric(metric, measured) != null) {
                return true;
            }
        }
        final Set<String> current = new HashSet<>(Arrays.asList(results.getMeasuredObjects()));
        for (String measured : snapshotResults.getMeasuredObjects()) {
            if (!current.contains(measured) && snapshotResults.getFractionForMetric(metric, measured) != null) {
                return true;
            }
        }
        return false;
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

    /// @return the elements of the results not compared with a snapshot of the files changed since a reference
    ///         ([Rows#notCompared]); empty without one
    @NotNull Set<String> notCompared() {
        return notCompared;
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

    /// Compares the results with a snapshot given in the EDT, every element of which is compared: for a model made
    /// with results, and tests. The display gives the rows of a comparison with a run or a snapshot of the files
    /// changed since a reference, with the elements not compared, through [#show].
    public void setSnapshotResults(@Nullable MetricsResult newSnapshotResults) {
        snapshotResults = newSnapshotResults;
        snapshotScopeResults = null;
        snapshotIcons = newSnapshotResults == null ? null : new ElementIcons(newSnapshotResults, level);
        countScope();
        findChanges();
        refresh();
    }

    public void setResults(MetricsResult newResults, @Nullable MetricsResult newSnapshotResults) {
        setResults(newResults, newSnapshotResults, null, null);
    }

    /**
     * Gives the rows to show and, when they are only some of the elements of the run, the whole run and the whole
     * snapshot too. Every element is compared with the snapshot, as {@link #setSnapshotResults} does: for a model made
     * with results, and tests; a comparison with a partial run or snapshot comes through {@link #show}.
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
        findChanges();
        refresh();
    }

    // Finds them again, for results given in the EDT, which sorts its rows at once as well; such results come
    // without the elements not compared in a comparison with a partial run or snapshot, nor whether the totals are,
    // which only the rows of the display tell
    private void findChanges() {
        notCompared = Set.of();
        totalsNotCompared = false;
        changed = changedElements(results, snapshotResults, profile);
    }

    // Rebuilds the columns and rows. The table creates its columns again, so that their headers, which explain the
    // metric and its thresholds in the language and the profile of now, are made again too
    private void refresh() {
        rebuild();
        fireTableStructureChanged();
    }

    // The rows of results given in the EDT, sorted and filtered at once, in it, also a large table: the display gives
    // the rows of its updates worked out off the EDT ([#show]), and only a model made with results, and tests, come here
    private void rebuild() {
        forgetSummaryValues();
        rebuildColumns();
        allRows = elementsOf(results, snapshotResults);
        longestValues = LongestValues.of(available.stream().map(MetricInstance::getMetric).toList(), allRows, results,
                snapshotResults, notCompared);
        rowsSort = null;
        updateRowsNow();
    }

    // The columns, in the saved order, and the sort column, from the sort asked for. Without a saved order the metrics
    // with thresholds go first, as they are what places the rows in the default order; each kind by abbreviation
    private void rebuildColumns() {
        final Map<String, MetricInstance> byId = new LinkedHashMap<>();
        final List<String> withLimits = new ArrayList<>();
        final List<String> withoutLimits = new ArrayList<>();
        metricsOf(results, snapshotResults).stream().sorted(new MetricAbbreviationComparator()).forEach(metric -> {
            final MetricInstance instance = profile.getMetricInstance(metric);
            if (instance != null) {
                byId.put(metric.getId(), instance);
                (ThresholdResolver.effectiveLimits(instance).isEmpty() ? withoutLimits : withLimits).add(metric.getId());
            }
        });
        someLimits = !withLimits.isEmpty();
        final List<String> known = new ArrayList<>(byId.size() + 1);
        known.add(ELEMENT_ID);
        known.addAll(withLimits);
        known.addAll(withoutLimits);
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

    // The column of the sort asked for wins by its id; without one that is still a column, or with a sort by change and
    // no snapshot, the rows are in the default order
    private void resolveSort() {
        final int column = wanted.columnId() == null ? -1 : columnIds.indexOf(wanted.columnId());
        if (column >= 0 && wanted.appliesTo(snapshotResults)) {
            sortColumn = column;
            ascending = wanted.ascending();
            sortBy = wanted.by();
        } else {
            sortColumn = NO_SORT_COLUMN;
            ascending = true;
            sortBy = SortBy.VALUE;
        }
    }

    /// A sort that a column, or worst first, gives the elements, made from the metrics of the columns and the
    /// thresholds of a profile, so that it can sort in any thread: in the EDT by the model, from the profile it shows,
    /// which the EDT may change later; off it by [#rows], from a copy of the profile. Missing values go
    /// first when ascending; elements with the same value go by name, in either direction. The order of the rows does
    /// not depend on the columns that are hidden: worst first looks at every metric. A sort by change is described in
    /// [SortBy].
    ///
    /// @param metric     the metric of the column, or null for the element column and worst first
    /// @param withLimits for worst first, the metrics with thresholds and their limits
    /// @param direction  for a sort by change, whether higher values of the metric are worse, better or neither, as its
    ///                   thresholds tell for a metric that the catalog does not say ([ThresholdResolver#direction])
    private record Ordering(@NotNull Sort sort, @Nullable Metric metric,
                            @NotNull List<Pair<Metric, List<Limit>>> withLimits, @NotNull Direction direction) {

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
                return new Ordering(sort, null, List.copyOf(withLimits), Direction.NEUTRAL);
            }
            final MetricInstance instance = ELEMENT_ID.equals(id) ? null : shown.stream()
                    .filter(candidate -> candidate.getMetric().getId().equals(id)).findFirst().orElseThrow();
            final Metric metric = instance == null ? null : instance.getMetric();
            final Direction direction = instance == null || sort.by() == SortBy.VALUE ? Direction.NEUTRAL
                    : ThresholdResolver.direction(instance.getMetric(), ThresholdResolver.effectiveLimits(instance));
            return new Ordering(sort, metric, List.of(), direction);
        }

        /// @param snapshot    the results the change of a sort by change is from; without them such a sort keeps the
        ///                    elements in the order they are in, as [#rows] and the model never ask for it then
        /// @param notCompared the elements not compared with a partial snapshot, which a sort by change puts after
        ///                    the removed ones
        /// @return the elements in this sort, a new list that does not change
        @NotNull List<String> sorted(@NotNull List<String> elements, @NotNull MetricsResult results,
                                     @Nullable MetricsResult snapshot, @NotNull Set<String> notCompared) {
            final List<String> sorted = new ArrayList<>(elements);
            final Comparator<String> byName = StringUtil::naturalCompare;
            if (sort.columnId() == null) {
                sorted.sort(worstFirst(sorted, results, withLimits).thenComparing(byName));
            } else if (metric != null && sort.by() != SortBy.VALUE) {
                if (snapshot != null) {
                    sorted.sort(byChange(sorted, metric, direction, sort.by() == SortBy.RELATIVE_CHANGE, results,
                            snapshot, notCompared).thenComparing(byName));
                }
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

    // How a row goes in a sort by change: by its group, then by how much it worsened, most first, then by how much
    // its value worsened, for the same relative change
    private record Change(int group, double worsening, double absolute) {
        // A value in both results
        static final int COMPARED = 0;
        static final int ONLY_CURRENT = 1;
        static final int ONLY_PREVIOUS = 2;
        // A value now, of an element not compared with a partial snapshot
        static final int NOT_COMPARED = 3;
        static final int NO_VALUE = 4;
    }

    // By change, from the change of each row computed once per sort
    private static Comparator<String> byChange(List<String> rows, Metric metric, Direction direction,
                                               boolean relative, MetricsResult results, MetricsResult snapshot,
                                               Set<String> notCompared) {
        final Map<String, Change> changes = new HashMap<>(rows.size());
        for (String row : rows) {
            ProgressManager.checkCanceled();
            final Double current = results.getValueForMetric(metric, row);
            changes.put(row, notCompared.contains(row)
                    ? new Change(current != null && !current.isNaN() ? Change.NOT_COMPARED : Change.NO_VALUE, 0, 0)
                    : change(current, snapshot.getValueForMetric(metric, row), direction, relative));
        }
        return Comparator.<String>comparingInt(row -> changes.get(row).group())
                .thenComparing(Comparator.<String>comparingDouble(row -> changes.get(row).worsening()).reversed())
                .thenComparing(Comparator.<String>comparingDouble(row -> changes.get(row).absolute()).reversed());
    }

    // How a value and the one of the snapshot go in a sort by change (SortBy); NaN is no value
    private static Change change(@Nullable Double current, @Nullable Double previous, Direction direction,
                                 boolean relative) {
        final boolean hasCurrent = current != null && !current.isNaN();
        final boolean hasPrevious = previous != null && !previous.isNaN();
        if (!hasCurrent || !hasPrevious) {
            return new Change(hasCurrent ? Change.ONLY_CURRENT : hasPrevious ? Change.ONLY_PREVIOUS : Change.NO_VALUE,
                    0, 0);
        }
        final double delta = current.equals(previous) ? 0 : current - previous;
        final double absolute = worsening(delta, direction);
        if (!relative || delta == 0) {
            return new Change(Change.COMPARED, absolute, absolute);
        }
        // From 0 a change is infinitely large; from an infinite value, an infinite change has no size to speak of
        final double ratio = previous == 0 ? Math.copySign(Double.POSITIVE_INFINITY, delta)
                : delta / Math.abs(previous);
        return new Change(Change.COMPARED, Double.isNaN(ratio) ? 0 : worsening(ratio, direction), absolute);
    }

    // How much a change worsens a value of a metric: negative for an improvement; its size when neither is worse
    private static double worsening(double delta, Direction direction) {
        if (delta == 0) {
            return 0;   // the same zero, not -0.0, for every row without a change, whatever the direction
        }
        return switch (direction) {
            case HIGHER_IS_WORSE -> delta;
            case HIGHER_IS_BETTER -> -delta;
            case NEUTRAL -> Math.abs(delta);
        };
    }

    // How bad a row is by its current values: a row only in the snapshot has none. The crossing is the one with the
    // largest excess among the values of the worst severity, as that of a hot spot (HotSpot#mostExceeded); null when no
    // value is beyond a threshold
    private record Problems(@Nullable Crossing worst, int count) {
        static final Problems NONE = new Problems(null, 0);
        // As the hot spots (HotSpot#WORST_FIRST); a row without problems goes last
        static final Comparator<Problems> WORST_FIRST =
                Comparator.comparing(Problems::worst, Comparator.nullsLast(Crossing.WORST_FIRST))
                        .thenComparing(Comparator.comparingInt(Problems::count).reversed());
    }

    // Worst first, from the problems of each row computed once per sort
    private static Comparator<String> worstFirst(List<String> rows, MetricsResult results,
                                                 List<Pair<Metric, List<Limit>>> withLimits) {
        final Map<String, Problems> problems = new HashMap<>(rows.size());
        for (String row : rows) {
            ProgressManager.checkCanceled();
            problems.put(row, problems(results, row, withLimits));
        }
        return Comparator.comparing(problems::get, Problems.WORST_FIRST);
    }

    private static Problems problems(MetricsResult results, String row, List<Pair<Metric, List<Limit>>> withLimits) {
        final List<Crossing> crossings = new ArrayList<>();
        for (Pair<Metric, List<Limit>> metricLimits : withLimits) {
            final Double value = results.getValueForMetric(metricLimits.getFirst(), row);
            final Assessment assessment = ThresholdResolver.assess(metricLimits.getSecond(), value);
            if (assessment.severity().isProblem() && value != null) {
                final Limit limit = Objects.requireNonNull(assessment.crossed());
                crossings.add(new Crossing(metricLimits.getFirst(), value, limit, assessment.severity(),
                        Crossing.excess(value, limit)));
            }
        }
        return crossings.stream().min(Crossing.WORST_FIRST)
                .map(worst -> new Problems(worst, crossings.size())).orElse(Problems.NONE);
    }
}
