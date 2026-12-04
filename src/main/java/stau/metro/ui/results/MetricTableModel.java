package stau.metro.ui.results;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.util.Pair;
import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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
import stau.metro.run.MetricsResult;
import stau.metro.settings.MetricTableSpecification;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.ThresholdResolver;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.util.*;

/// The table of one level of results: a column for the element and one for each metric, and a row for each measured
/// object, nothing else. When there are several, their Total and Average are offered for the footer of the table by
/// [#hasSummaryRows()] and [#getSummaryValueAt]. The rows may be only some of the elements of the run, as with "only
/// warnings"; the Total and the Average are always those of the whole run of the level, its scope (see
/// [#getScopeResults()]). With a snapshot, the values of the metrics are (current, snapshot)
/// pairs and the rows are those of either run. The model sorts its own rows, so a view row is a model row.
///
/// The order of the columns is the saved one, completed with the columns it lacks, by abbreviation.
///
/// The rows sort by the saved sort column; without one that is still a column, they are in the default order, worst
/// first: by the worst severity of their current values (error, warning, then none), the largest excess over a
/// threshold, the number of metrics beyond one, and the name.
class MetricTableModel extends AbstractTableModel implements MetricRows {

    @NonNls
    private static final String ELEMENT_ID = "@element";
    /** {@link #getSortColumn()} when the rows are in the default order */
    static final int NO_SORT_COLUMN = -1;

    private final MetricLevel level;
    private final MetricTableSpecification tableSpecification;
    private MetricsProfile profile;
    private MetricsResult results;
    private @Nullable MetricsResult snapshotResults = null;
    // The whole run of the level, and the whole snapshot, when the rows above are only some of their elements; null
    // when the rows are all of them
    private @Nullable MetricsResult scopeResults = null;
    private @Nullable MetricsResult snapshotScopeResults = null;
    // the ids of the columns, in order, and the metric instance of each metric column (null for the element)
    private List<String> columnIds = List.of();
    private List<@Nullable MetricInstance> instances = List.of();
    private List<String> rows = List.of();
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
        rebuild();
    }

    void setProfile(@NotNull MetricsProfile profile) {
        this.profile = profile;
        refresh();
    }

    public void changeSort(int column, boolean ascending) {
        sortColumn = column;
        this.ascending = ascending;
        tableSpecification.setSort(column, getColumnId(column), ascending);
        sortRows();
        fireTableDataChanged();
    }

    /** Forgets the sort column: the rows go back to the default order, worst first. */
    void sortWorstFirst() {
        sortColumn = NO_SORT_COLUMN;
        ascending = true;
        tableSpecification.setSort(0, null, true);
        sortRows();
        fireTableDataChanged();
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
        if (scopeResults == null && snapshotScopeResults == null) {
            return rows.size();
        }
        final Set<String> keys = new HashSet<>(Arrays.asList(getScopeResults().getMeasuredObjects()));
        final MetricsResult snapshotScope = snapshotScopeResults != null ? snapshotScopeResults : snapshotResults;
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
        if (level == MetricLevel.PROJECT) {
            return MetroBundle.message("ui.element.project");
        }
        Object original = results.getOriginalForMeasuredObject(value);
        if (original == null && snapshotResults != null) {
            original = snapshotResults.getOriginalForMeasuredObject(value);
        }
        return original instanceof FileType fileType ? fileType.getDescription() : value;
    }

    public MetricInstance getMetricForColumn(int column) {
        return instances.get(column);
    }

    public MetricInstance[] getMetricInstances() {
        return instances.stream().filter(Objects::nonNull).toArray(MetricInstance[]::new);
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
        return snapshotResults != null && hasValues(results, metric) && hasValues(snapshotResults, metric);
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
        refresh();
    }

    // Rebuilds the columns and rows. The table creates its columns again, so that their headers, which explain the
    // metric and its thresholds in the language and the profile of now, are made again too
    private void refresh() {
        rebuild();
        fireTableStructureChanged();
    }

    private void rebuild() {
        final Set<Metric> metrics = new LinkedHashSet<>(Arrays.asList(results.getMetrics()));
        if (snapshotResults != null) {
            metrics.addAll(Arrays.asList(snapshotResults.getMetrics()));
        }
        final Map<String, MetricInstance> byId = new LinkedHashMap<>();
        metrics.stream().sorted(new MetricAbbreviationComparator()).forEach(metric -> {
            final MetricInstance instance = profile.getMetricInstance(metric);
            if (instance != null) {
                byId.put(metric.getId(), instance);
            }
        });
        final List<String> known = new ArrayList<>(byId.size() + 1);
        known.add(ELEMENT_ID);
        known.addAll(byId.keySet());
        columnIds = ColumnOrder.complete(tableSpecification.getColumnOrder(), known);
        final List<@Nullable MetricInstance> ordered = new ArrayList<>(columnIds.size());
        for (String id : columnIds) {
            ordered.add(byId.get(id));
        }
        instances = ordered;

        final Set<String> keys = new LinkedHashSet<>(Arrays.asList(results.getMeasuredObjects()));
        if (snapshotResults != null) {
            keys.addAll(Arrays.asList(snapshotResults.getMeasuredObjects()));
        }
        rows = new ArrayList<>(keys);
        resolveSort();
        sortRows();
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

    // Missing values first when ascending; rows with the same value by name, in either direction
    private void sortRows() {
        final Comparator<String> byName = StringUtil::naturalCompare;
        final Comparator<String> byColumn;
        if (sortColumn == NO_SORT_COLUMN) {
            rows.sort(worstFirst().thenComparing(byName));
            return;
        }
        if (isElementColumn(sortColumn)) {
            byColumn = ascending ? byName : byName.reversed();
            rows.sort(byColumn);
            return;
        }
        final Metric metric = instances.get(sortColumn).getMetric();
        Comparator<String> byValue = Comparator.comparing(row -> results.getValueForMetric(metric, row),
                Comparator.nullsFirst(Comparator.<Double>naturalOrder()));
        if (!ascending) {
            byValue = byValue.reversed();
        }
        rows.sort(byValue.thenComparing(byName));
    }

    // How bad a row is by its current values: a row only in the snapshot has none
    private record Problems(int severity, double maxExcess, int count) {
        static final Problems NONE = new Problems(0, 0, 0);
    }

    // Worst first, from the problems of each row computed once per sort
    private Comparator<String> worstFirst() {
        final List<Pair<Metric, List<Limit>>> withLimits = new ArrayList<>();
        for (MetricInstance instance : instances) {
            if (instance != null) {
                final List<Limit> limits = ThresholdResolver.effectiveLimits(instance);
                if (!limits.isEmpty()) {
                    withLimits.add(Pair.create(instance.getMetric(), limits));
                }
            }
        }
        final Map<String, Problems> problems = new HashMap<>(rows.size());
        for (String row : rows) {
            problems.put(row, problems(row, withLimits));
        }
        return Comparator.<String>comparingInt(row -> problems.get(row).severity()).reversed()
                .thenComparing(Comparator.<String>comparingDouble(row -> problems.get(row).maxExcess()).reversed())
                .thenComparing(Comparator.<String>comparingInt(row -> problems.get(row).count()).reversed());
    }

    private Problems problems(String row, List<Pair<Metric, List<Limit>>> withLimits) {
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
