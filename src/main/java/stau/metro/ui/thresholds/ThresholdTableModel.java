package stau.metro.ui.thresholds;

import stau.metro.core.Metric;
import stau.metro.help.ThresholdTexts;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsResult;
import javax.swing.table.AbstractTableModel;
import java.util.List;

/// The metrics whose thresholds are edited, one per row: name, abbreviation, the smallest and the largest value of the
/// results and the thresholds in force. Read-only: the thresholds are edited below the table.
public class ThresholdTableModel extends AbstractTableModel {

    private static final int NAME_COLUMN = 0;
    private static final int ABBREVIATION_COLUMN = 1;
    private static final int MINIMUM_COLUMN = 2;
    private static final int MAXIMUM_COLUMN = 3;
    private static final int COLUMNS = 5;

    private final List<MetricInstance> metrics;
    private final MetricsResult result;

    public ThresholdTableModel(final List<MetricInstance> metrics, final MetricsResult result) {
        this.metrics = metrics;
        this.result = result;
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
            case MINIMUM_COLUMN -> MetricValueFormat.format(metric, result.getMinimumForMetric(metric));
            case MAXIMUM_COLUMN -> MetricValueFormat.format(metric, result.getMaximumForMetric(metric));
            default -> ThresholdTexts.limitsSummary(instance);
        };
    }

    public MetricInstance getMetricInstance(final int row) {
        return metrics.get(row);
    }
}
