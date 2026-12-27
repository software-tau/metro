package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.profile.MetricInstance;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.ThresholdResolver;

import java.awt.Font;
import java.awt.FontMetrics;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/// How wide the values of the metric columns of a results table are ([LongestValues]), in its font: what makes a column
/// as wide as its values and puts its severity icons one under the other.
final class ValueWidths {

    /// @param text the width of the widest text of the column, 0 without values
    /// @param icon whether some value of it has a severity icon
    record Widest(int text, boolean icon) {
    }

    private final ResultsTable table;
    private final Map<Integer, Widest> byColumn = new HashMap<>();
    private @Nullable Font measuredFont = null;

    ValueWidths(@NotNull ResultsTable table) {
        this.table = table;
    }

    /// The table has other values or other columns.
    void forget() {
        byColumn.clear();
    }

    /// @param modelColumn a metric column of the model of the table, which is a [MetricTableModel]
    @NotNull Widest of(int modelColumn) {
        if (!table.getFont().equals(measuredFont)) {
            measuredFont = table.getFont();
            byColumn.clear();
        }
        return byColumn.computeIfAbsent(modelColumn, this::measure);
    }

    private Widest measure(int modelColumn) {
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final MetricInstance instance = model.getMetricForColumn(modelColumn);
        final Metric metric = instance.getMetric();
        final LongestValues longest = model.longestValues(metric);
        final int changed = widest(longest.earlier(), value -> MetricValueFormat.format(metric, value))
                + widest(longest.later(), value -> MetricCellRenderer.WIDEST_CHANGE_ARROW
                + MetricValueFormat.format(metric, value));
        final int added = widest(longest.added(),
                value -> MetricCellRenderer.comparisonText(metric, value, null, false));
        final int removed = widest(longest.removed(),
                value -> MetricCellRenderer.comparisonText(metric, null, value, false));
        final int alone = widest(longest.alone(), value -> MetricValueFormat.format(metric, value));
        // A limit that some value is beyond, the least or the greatest one is
        final List<Limit> limits = ThresholdResolver.warningLimits(instance);
        final boolean icon = longest.least() <= longest.greatest() && (isProblem(limits, longest.least())
                || isProblem(limits, longest.greatest()));
        return new Widest(Math.max(Math.max(alone, changed), Math.max(added, removed)), icon);
    }

    private static boolean isProblem(List<Limit> limits, double value) {
        return ThresholdResolver.assess(limits, value).severity().isProblem();
    }

    // With the widest digit in the place of each one, as each value stands for all those with as many
    private int widest(Collection<Double> values, Function<Double, String> text) {
        final FontMetrics plain = table.getFontMetrics(table.getFont());
        // What got worse, which in some fonts is the narrower one
        final FontMetrics bold = table.getFontMetrics(table.getFont().deriveFont(Font.BOLD));
        char widestDigit = '0';
        for (char digit = '1'; digit <= '9'; digit++) {
            if (plain.charWidth(digit) > plain.charWidth(widestDigit)) {
                widestDigit = digit;
            }
        }
        int widest = 0;
        for (Double value : values) {
            final String longest = text.apply(value).replaceAll("[0-9]", String.valueOf(widestDigit));
            widest = Math.max(widest, Math.max(plain.stringWidth(longest), bold.stringWidth(longest)));
        }
        return widest;
    }
}
