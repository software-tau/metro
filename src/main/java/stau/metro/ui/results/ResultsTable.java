package stau.metro.ui.results;

import com.intellij.openapi.util.Pair;
import com.intellij.pom.Navigatable;
import com.intellij.ui.Cell;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.export.MarkdownTable;
import stau.metro.core.Metric;
import stau.metro.help.MetricHelpRenderer;
import stau.metro.help.ThresholdTexts;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.i18n.MetricHelpBundle;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsRun;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.ThresholdResolver;
import stau.metro.ui.LiteralText;

import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.event.TableModelEvent;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.function.Supplier;

/**
 * The table of one level of results. When the mouse rests on a cell it says what the cell is of, the element and the
 * metric, with the value, its thresholds and its acceptance; the text is built then, not on every paint.
 */
final class ResultsTable extends NavigatableTable {

    // Null while the JBTable constructor runs (it sets the model, which calls tableChanged)
    private @Nullable Runnable structureListener = null;
    private @Nullable Runnable rowsListener = null;
    // The selected elements, to select them again when sorting or new results rebuild the rows
    private List<String> selectedObjects = List.of();
    // The element of the lead row, selected last so that it stays the lead (what autoscroll and the keys move from)
    private @Nullable String leadObject = null;
    private boolean refreshing = false;
    private boolean fittingColumn = false;
    // The whole run the table shows a level of, for the evolution of a column; null when the table is not in a view
    private Supplier<@Nullable MetricsRun> runSource = () -> null;
    // Tells the accepted values; null when the table is not in a view
    private @Nullable AcceptanceActions acceptances = null;

    ResultsTable() {
        getSelectionModel().addListSelectionListener(event -> {
            if (!refreshing && getModel() instanceof MetricTableModel model) {
                selectedObjects = Arrays.stream(getSelectedRows())
                        .mapToObj(model::getMeasuredObjectAtRow).filter(Objects::nonNull).toList();
                final int lead = getSelectionModel().getLeadSelectionIndex();
                leadObject = lead >= 0 && isRowSelected(lead) ? model.getMeasuredObjectAtRow(lead) : null;
            }
        });
    }

    /**
     * @param source the whole run the table shows a level of, as it is now
     */
    void setRunSource(@NotNull Supplier<@Nullable MetricsRun> source) {
        runSource = source;
    }

    /**
     * @param acceptances tells the values of the run that the project accepts
     */
    void setAcceptances(@NotNull AcceptanceActions acceptances) {
        this.acceptances = acceptances;
    }

    /**
     * @return the whole run the table shows a level of; null when the table shows none
     */
    @Nullable MetricsRun run() {
        return runSource.get();
    }

    /**
     * @return the element of the lead row when it is selected, otherwise of the first selected row; null when no row
     * of an element is selected
     */
    @Nullable String selectedElement() {
        if (!(getModel() instanceof MetricTableModel model)) {
            return null;
        }
        final int lead = getSelectionModel().getLeadSelectionIndex();
        final String leadElement = lead >= 0 && isRowSelected(lead) ? model.getMeasuredObjectAtRow(lead) : null;
        return leadElement != null ? leadElement : model.getMeasuredObjectAtRow(getSelectedRow());
    }

    /**
     * @param listener runs after the table recreated its columns because the model's structure changed or the model
     *                 was replaced
     */
    void setStructureListener(@Nullable Runnable listener) {
        structureListener = listener;
    }

    /**
     * @param listener runs after the rows changed and the columns did not, as when the table is filtered or sorted
     */
    void setRowsListener(@Nullable Runnable listener) {
        rowsListener = listener;
    }

    @Override
    public void tableChanged(TableModelEvent e) {
        final boolean structure = e == null || e.getFirstRow() == TableModelEvent.HEADER_ROW;
        // The selected column, which JTable forgets with the rows when they all change, as after a sort worked out
        // off the EDT: the actions of a column (Charts..., Explain This Metric) read it
        final ListSelectionModel columnSelection = getColumnModel().getSelectionModel();
        final int column = structure ? -1 : columnSelection.getLeadSelectionIndex();
        refreshing = true;
        try {
            restoreSelection(() -> {
                super.tableChanged(e);   // clears the selection
                reselectObjects();
                if (column >= 0 && column < getColumnCount() && columnSelection.isSelectionEmpty()) {
                    setColumnSelectionInterval(column, column);
                }
            });
        } finally {
            refreshing = false;
        }
        if (!structure) {
            fitRowHeight();   // the rows may be the first ones; after a change of the columns installRenderers does it
        }
        final Runnable listener = structure ? structureListener : rowsListener;
        if (listener != null) {
            listener.run();
        }
    }

    // Selects again the elements that were selected before the rows were rebuilt, the lead last. One pass maps each
    // element to its row, so the cost is linear in the rows; the rows are selected as contiguous ranges in one batch.
    private void reselectObjects() {
        // The fields are still null while the JBTable constructor runs, and the model is not ours yet
        if (!(getModel() instanceof MetricTableModel model) || selectedObjects == null || selectedObjects.isEmpty()) {
            return;
        }
        final Set<String> wanted = new HashSet<>(selectedObjects);
        final int rowCount = model.getElementRowCount();
        final boolean[] selected = new boolean[rowCount];
        int leadRow = -1;
        for (int row = 0; row < rowCount; row++) {
            final String measured = model.getMeasuredObjectAtRow(row);
            if (measured != null && wanted.contains(measured)) {
                selected[row] = true;
                if (measured.equals(leadObject)) {
                    leadRow = row;
                }
            }
        }
        final ListSelectionModel selection = getSelectionModel();
        selection.setValueIsAdjusting(true);
        try {
            int row = 0;
            while (row < rowCount) {
                if (!selected[row]) {
                    row++;
                    continue;
                }
                final int first = row;
                while (row < rowCount && selected[row]) {
                    row++;
                }
                selection.addSelectionInterval(first, row - 1);
            }
            if (leadRow >= 0) {
                selection.addSelectionInterval(leadRow, leadRow);   // already selected: only becomes the lead
            }
        } finally {
            selection.setValueIsAdjusting(false);
        }
    }

    /**
     * Gives every column its renderers; the table recreates its columns with default ones when the structure
     * changes.
     */
    void installRenderers() {
        final MetricTableModel model = (MetricTableModel) getModel();
        final TableColumnModel columnModel = getColumnModel();
        for (int i = 0; i < model.getColumnCount(); i++) {
            final TableColumn column = columnModel.getColumn(i);
            if (model.isElementColumn(i)) {
                column.setCellRenderer(new MetricCellRenderer(null));
                column.setHeaderRenderer(new HeaderRenderer(null, model, SwingConstants.LEFT));
            } else {
                final MetricInstance metricInstance = model.getMetricForColumn(i);
                final TableCellRenderer renderer = new MetricCellRenderer(metricInstance);
                column.setCellRenderer(renderer);
                column.setHeaderRenderer(new HeaderRenderer(MetricHelpRenderer.headerTooltip(metricInstance), model,
                        SwingConstants.RIGHT));
            }
        }
        fitRowHeight();
    }

    /**
     * Makes the rows as high as their cells need. A JBTable works that out by itself, but not when the look and feel is
     * installed again before it has rows, as the IDE does when it opens a tool window that was hidden while the theme
     * changed: it then keeps the height JTable starts with, which is too low. Every row has the same kind of cells, so
     * the first one is enough.
     */
    private void fitRowHeight() {
        if (getRowCount() == 0 || !(getModel() instanceof MetricTableModel)) {
            return;
        }
        int height = 0;
        for (int column = 0; column < getColumnCount(); column++) {
            // Selected and focused, as JBTable measures them: the border of the focus is the highest
            height = Math.max(height, getCellRenderer(0, column)
                    .getTableCellRendererComponent(this, getValueAt(0, column), true, true, 0, column)
                    .getPreferredSize().height);
        }
        if (height > getRowHeight()) {
            setRowHeight(height);
        }
    }

    /**
     * The width a double click on the edge of the header gives the column: in a comparison, with room for both values
     * of its cells, though those without it show only one ({@link MetricCellRenderer}).
     */
    @Override
    public int getExpandedColumnWidth(int column) {
        fittingColumn = true;
        try {
            // The platform measures the cells, and the column has the spacing between them too: without it the
            // widest one is a pixel short
            return super.getExpandedColumnWidth(column) + getColumnModel().getColumnMargin();
        } finally {
            fittingColumn = false;
        }
    }

    /**
     * The width that a metric column needs for both values of a comparison, in its cells and in the Total and Average
     * rows under them, which share it.
     *
     * @return 0 when no value of the column changed
     */
    int comparisonWidth(@NotNull TableColumn column) {
        if (!(getModel() instanceof MetricTableModel model) || !model.hasSnapshot()
                || !(column.getCellRenderer() instanceof MetricCellRenderer renderer)) {
            return 0;
        }
        final int modelColumn = column.getModelIndex();
        final int viewColumn = convertColumnIndexToView(modelColumn);
        if (viewColumn >= 0 && getRowCount() > 0) {
            prepareRenderer(renderer, 0, viewColumn);   // it has the border of a cell once it has shown one
        }
        int widest = 0;
        int measured = 0;
        for (int row = 0; row < model.getRowCount() && measured < TableColumnLayout.MEASURED_ROWS; row++) {
            if (model.getValueAt(row, modelColumn) instanceof Pair<?, ?> pair && MetricCellRenderer.hasBothValues(pair)) {
                widest = Math.max(widest, renderer.comparisonWidth(this, pair, false, false));
                measured++;
            }
        }
        if (model.hasSummaryRows()) {
            for (boolean total : new boolean[]{true, false}) {
                if (model.getSummaryValueAt(modelColumn, total) instanceof Pair<?, ?> pair
                        && MetricCellRenderer.hasBothValues(pair)) {
                    widest = Math.max(widest, renderer.comparisonWidth(this, pair, total, !total));
                }
            }
        }
        return widest == 0 ? 0 : widest + getColumnModel().getColumnMargin();
    }

    /**
     * @return whether the cells are being measured to fit the width of their column to them
     */
    boolean isFittingColumn() {
        return fittingColumn;
    }

    /**
     * @return what quick search matches in a cell: the text shown for an element, nothing for a value
     */
    @NotNull String speedSearchText(@Nullable Object value, @NotNull Cell cell) {
        if (cell.row < 0 || cell.column < 0 || !(getModel() instanceof MetricTableModel model)
                || !model.isElementColumn(convertColumnIndexToModel(cell.column))) {
            return "";
        }
        return value instanceof String text ? model.getElementText(cell.row, text) : "";
    }

    @Override
    protected @NotNull String cellText(int viewRow, int viewColumn) {
        if (!(getModel() instanceof MetricTableModel model)) {
            return super.cellText(viewRow, viewColumn);
        }
        final int modelColumn = convertColumnIndexToModel(viewColumn);
        final Object value = getValueAt(viewRow, viewColumn);
        if (model.isElementColumn(modelColumn)) {
            return value instanceof String text ? model.getElementText(viewRow, text) : "";
        }
        return MetricCellRenderer.valueText(model.getMetricForColumn(modelColumn).getMetric(), value, false);
    }

    // The marker stands for the icon of the cell: the severity of the current value. The thresholds of the column are
    // resolved once, not for each of its cells
    @Override
    protected @NotNull IntFunction<@NotNull String> markdownColumn(int viewColumn) {
        final int modelColumn = convertColumnIndexToModel(viewColumn);
        if (!(getModel() instanceof MetricTableModel model) || model.isElementColumn(modelColumn)) {
            return super.markdownColumn(viewColumn);
        }
        final List<Limit> limits = ThresholdResolver.warningLimits(model.getMetricForColumn(modelColumn));
        return viewRow -> {
            final Object value = getValueAt(viewRow, viewColumn);
            final Object current = value instanceof Pair<?, ?> pair ? pair.getFirst() : value;
            final Severity severity = ThresholdResolver.assess(limits,
                    current instanceof Double number ? number : null).severity();
            return MarkdownTable.marked(cellText(viewRow, viewColumn), severity);
        };
    }

    @Override
    protected boolean isNumberColumn(int viewColumn) {
        return getModel() instanceof MetricTableModel model
                && !model.isElementColumn(convertColumnIndexToModel(viewColumn));
    }

    @Override
    protected @Nullable Supplier<@Nullable Navigatable> locate(int viewRow) {
        if (!(getModel() instanceof MetricTableModel model)) {
            return null;
        }
        // The model sorts itself: view row == model row
        final String measured = model.getMeasuredObjectAtRow(viewRow);
        return measured == null ? null : elementOf(model.getResults(), measured);
    }

    @Override
    protected @Nullable @Nls String whyNotOpened(int viewRow) {
        if (!(getModel() instanceof MetricTableModel model)) {
            return null;
        }
        final String measured = model.getMeasuredObjectAtRow(viewRow);
        return measured == null ? null : missingCode(model.level(),
                Arrays.asList(model.getResults().getMeasuredObjects()).contains(measured));
    }

    @Override
    public @Nullable String getToolTipText(@NotNull MouseEvent event) {
        final Point point = event.getPoint();
        final List<String> tooltip = tooltipLines(rowAtPoint(point), columnAtPoint(point));
        return tooltip.isEmpty() ? super.getToolTipText(event) : LiteralText.html(tooltip);
    }

    /**
     * The lines of the tooltip of a cell, in plain text. The element goes first, as its column and the header may be
     * scrolled out of sight; then the metric with what {@link #cellTooltip} says of the value or, without thresholds,
     * the value, and whether it is accepted. On the name column, the values of the row beyond a threshold, which place
     * it in the default order even when their columns are not in sight.
     *
     * @return no lines for a cell without a value, nor for the name of a row without values beyond a threshold, whose
     * renderer has the whole name when it is cut
     */
    @NotNull List<String> tooltipLines(int row, int column) {
        if (row < 0 || column < 0 || !(getModel() instanceof MetricTableModel model)) {
            return List.of();
        }
        final String element = model.getMeasuredObjectAtRow(row);
        if (element == null) {
            return List.of();
        }
        final String name = model.getElementText(row, element);
        final int modelColumn = convertColumnIndexToModel(column);
        if (model.isElementColumn(modelColumn)) {
            return crossings(model, element, Arrays.asList(model.getMetricInstances())).stream()
                    .map(crossing -> withAcceptance(HotSpotTexts.crossing(crossing), element, crossing))
                    .reduce((first, second) -> MetroBundle.message("summary.joined", first, second))
                    .map(crossings -> List.of(name, crossings)).orElse(List.of());
        }
        final MetricInstance instance = model.getMetricForColumn(modelColumn);
        final Metric metric = instance.getMetric();
        final String said = cellTooltip(row, column);
        final Object value = getValueAt(row, column);
        final Object current = value instanceof Pair<?, ?> pair ? pair.getFirst() : value;
        final boolean changed = value instanceof Pair<?, ?> pair
                && !Objects.equals(pair.getFirst(), pair.getSecond());
        // what the thresholds say of a value within them does not have the value; only a change says it before
        String text = !changed && current instanceof Double now
                ? ThresholdTexts.valueLine(metric, now, ThresholdResolver.assess(instance, now))
                : said != null ? said : MetricCellRenderer.valueText(metric, value, false);
        if (text.isEmpty()) {
            return List.of();
        }
        if (current instanceof Double) {
            for (Crossing crossing : crossings(model, element, List.of(instance))) {
                text = withAcceptance(text, element, crossing);
            }
        }
        return List.of(name, MetricHelpBundle.message("threshold.cell.named", metric.getDisplayName(),
                metric.getAbbreviation(), text));
    }

    private static List<Crossing> crossings(MetricTableModel model, String element, List<MetricInstance> instances) {
        return AcceptanceActions.crossings(model.getResults(), element, instances);
    }

    private @Nls String withAcceptance(@Nls String text, String element, Crossing crossing) {
        return acceptances == null ? text
                : HotSpotTexts.withAcceptance(text, crossing, acceptances.acceptanceOf(element, crossing));
    }

    /**
     * @return in plain text, the state of the cell in a comparison, then the assessment of the current value; null for
     * the element column, an empty cell and a metric without thresholds
     */
    @Nullable @Nls String cellTooltip(int row, int column) {
        if (row < 0 || column < 0 || !(getModel() instanceof MetricTableModel model)) {
            return null;
        }
        final int modelColumn = convertColumnIndexToModel(column);
        if (model.isElementColumn(modelColumn)) {
            return null;
        }
        final Object value = getValueAt(row, column);
        final MetricInstance instance = model.getMetricForColumn(modelColumn);
        final String diff = MetricCellRenderer.diffText(instance, value, false, false);
        final Object current = value instanceof Pair<?, ?> pair ? pair.getFirst() : value;
        final String assessment = !(current instanceof Double currentValue) ? null
                : ThresholdTexts.cellTooltip(instance.getMetric(), currentValue,
                        ThresholdResolver.assess(instance, currentValue));
        return diff == null ? assessment : assessment == null ? diff : diff + ". " + assessment;
    }
}
