package stau.metro.ui.thresholds;

import stau.metro.core.Metric;
import stau.metro.help.ThresholdTexts;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsResult;
import stau.metro.thresholds.ThresholdResolver;
import stau.metro.ui.profile.MetricFilter;
import javax.swing.table.AbstractTableModel;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

/// The metrics whose thresholds are edited, one per row: name, abbreviation, the smallest and the largest value of the
/// results and the thresholds in force. Read-only: the thresholds are edited below the table. A filter leaves out the
/// metrics whose name or abbreviation does not have its words; the metrics stay in the list the model was given.
public class ThresholdTableModel extends AbstractTableModel {

    private static final int NAME_COLUMN = 0;
    private static final int ABBREVIATION_COLUMN = 1;
    private static final int MINIMUM_COLUMN = 2;
    private static final int MAXIMUM_COLUMN = 3;
    private static final int COLUMNS = 5;

    private final List<MetricInstance> all;
    private final MetricsResult result;
    // The smallest and the largest value of each metric, kept as the table asks for them on every paint
    private final Map<Metric, Double> minimums = new HashMap<>();
    private final Map<Metric, Double> maximums = new HashMap<>();
    private List<MetricInstance> metrics;

    public ThresholdTableModel(final List<MetricInstance> metrics, final MetricsResult result) {
        this.all = metrics;
        this.metrics = metrics;
        this.result = result;
    }

    /// Shows only the metrics whose name or abbreviation has every word of `text` (ignoring case and accents); all of
    /// them for a blank text.
    public void setFilter(final String text) {
        final List<String> tokens = MetricFilter.tokenize(text);
        metrics = tokens.isEmpty() ? all
                : all.stream().filter(instance -> MetricFilter.acceptsName(instance.getMetric(), tokens)).toList();
        fireTableDataChanged();
    }

    /// @return the row of the metric, or -1 when the filter leaves it out
    public int rowOf(final MetricInstance instance) {
        return metrics.indexOf(instance);
    }

    @Override
    public int getRowCount() {
        return metrics.size();
    }

    @Override
    public int getColumnCount() {
        return COLUMNS;
    }

    @Override
    public boolean isCellEditable(final int rowNum, final int columnNum) {
        return false;
    }

    @Override
    public String getColumnName(final int columnNum) {
        return switch (columnNum) {
            case NAME_COLUMN -> MetroBundle.message("ui.thresholds.col-name");
            case ABBREVIATION_COLUMN -> MetroBundle.message("ui.thresholds.col-abbreviation");
            case MINIMUM_COLUMN -> MetroBundle.message("ui.thresholds.col-lower");
            case MAXIMUM_COLUMN -> MetroBundle.message("ui.thresholds.col-upper");
            default -> MetroBundle.message("thresholds.column");
        };
    }

    @Override
    public Class<?> getColumnClass(final int columnNum) {
        return String.class;
    }

    @Override
    public Object getValueAt(final int rowNum, final int columnNum) {
        final MetricInstance instance = metrics.get(rowNum);
        final Metric metric = instance.getMetric();
        return switch (columnNum) {
            case NAME_COLUMN -> metric.getDisplayName();
            case ABBREVIATION_COLUMN -> metric.getAbbreviation();
            case MINIMUM_COLUMN ->
                    MetricValueFormat.format(metric, known(minimums, metric, result::getMinimumForMetric));
            case MAXIMUM_COLUMN ->
                    MetricValueFormat.format(metric, known(maximums, metric, result::getMaximumForMetric));
            default -> ThresholdTexts.limitsSummary(instance);
        };
    }

    static boolean isValueColumn(final int columnNum) {
        return columnNum == MINIMUM_COLUMN || columnNum == MAXIMUM_COLUMN;
    }

    static boolean isNameColumn(final int columnNum) {
        return columnNum == NAME_COLUMN;
    }

    /// @return the texts of a column that are to be read whole: the names, the abbreviations and the thresholds, also
    /// once two of them are the user's; none for the columns of values, which are found when they are shown
    List<String> textsToFit(final int columnNum) {
        return switch (columnNum) {
            case NAME_COLUMN -> all.stream().map(instance -> instance.getMetric().getDisplayName()).toList();
            case ABBREVIATION_COLUMN -> all.stream().map(instance -> instance.getMetric().getAbbreviation()).toList();
            case MINIMUM_COLUMN, MAXIMUM_COLUMN -> List.of();
            default -> all.stream().flatMap(instance -> Stream.of(instance, withOwnThresholds(instance)))
                    .map(ThresholdTexts::limitsSummary).toList();
        };
    }

    // Its warning and its error replaced by ones of the user, on the side of those of the catalog
    private static MetricInstance withOwnThresholds(final MetricInstance instance) {
        final Metric metric = instance.getMetric();
        final MetricInstance own = new MetricInstance(metric);
        final Side side = ThresholdResolver.referenceValue(metric, Side.BELOW, ThresholdLevel.WARNING) == null
                ? Side.ABOVE : Side.BELOW;
        for (ThresholdLevel level : ThresholdLevel.values()) {
            own.setThreshold(side, level, new ThresholdSetting.Custom(10));
        }
        return own;
    }

    // A metric without values is known too, as null
    private static Double known(final Map<Metric, Double> values, final Metric metric,
                                final Function<Metric, Double> find) {
        if (!values.containsKey(metric)) {
            values.put(metric, find.apply(metric));
        }
        return values.get(metric);
    }

    public MetricInstance getMetricInstance(final int row) {
        return metrics.get(row);
    }
}
