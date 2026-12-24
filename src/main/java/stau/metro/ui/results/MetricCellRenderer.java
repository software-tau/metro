package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.editor.colors.ColorKey;
import com.intellij.openapi.editor.colors.EditorColors;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.util.Pair;
import com.intellij.ui.ColoredTableCellRenderer;
import com.intellij.ui.SimpleTextAttributes;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.profile.MetricInstance;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.ThresholdResolver;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.ui.LiteralText;

import javax.accessibility.AccessibleContext;
import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.table.TableColumnModel;
import java.awt.*;
import java.util.List;
import java.util.Objects;

import static com.intellij.ui.speedSearch.SpeedSearchUtil.appendFragmentsForSpeedSearch;

class MetricCellRenderer extends ColoredTableCellRenderer {

    // Markers of a new and a removed element in a comparison, so that they do not depend on the colour; the cells of
    // a change show "current/previous", so these are not confused with the sign of a difference
    private static final String NEW_MARK = "+";
    private static final String REMOVED_MARK = "\u2212";

    private final MetricInstance metricInstance;
    // Of the cell in progress, for its accessible name
    private @Nullable Assessment assessment = null;
    private @Nullable String cellName = null;
    // Of the cell in progress, for its accessible description, which is built only when it is asked for
    private @Nullable JTable describedTable = null;
    private int describedRow = -1;
    private int describedColumn = -1;

    MetricCellRenderer(MetricInstance metricInstance) {
        this.metricInstance = metricInstance;
        setOpaque(false);
        setIconOpaque(false);
        setTransparentIconBackground(true);
    }

    @Override
    protected void customizeCellRenderer(JTable table, @Nullable Object value, boolean selected,
                                         boolean hasFocus, int row, int column) {
        assessment = null;
        describedTable = null;
        cellName = null;
        LiteralText.setToolTip(this, List.of());
        customize(table, value, selected, row, column);
        if (metricInstance != null) {
            describe(table, value, row, column);
        }
    }

    // A JTable cell is read through the renderer's accessible name and description
    private void describe(JTable table, @Nullable Object value, int row, int column) {
        final MetricRows model = (MetricRows) table.getModel();
        final String diff = diffText(metricInstance.getMetric(), value, model.isAverageRow(row));
        final String text = diff != null ? diff : toString();
        final String name = assessment == null ? text : switch (assessment.severity()) {
            case WARNING -> MetroBundle.message("cell.accessible.severity", text,
                    MetroBundle.message("summary.severity.warning"));
            case ERROR -> MetroBundle.message("cell.accessible.severity", text,
                    MetroBundle.message("summary.severity.error"));
            case NONE, OK -> text;
        };
        cellName = name.isEmpty() ? null : name;
        describedTable = table;
        describedRow = row;
        describedColumn = column;
    }

    /**
     * @return the state of a cell of a comparison with its values (new, removed or changed, with the change, as
     * "+3 (+25%)"), or null for a cell without a change, without a comparison or without values
     */
    static @Nullable @Nls String diffText(@NotNull Metric metric, @Nullable Object value, boolean average) {
        if (!(value instanceof Pair<?, ?> pair)) {
            return null;
        }
        final Double current = pair.getFirst() instanceof Double d ? d : null;
        final Double previous = pair.getSecond() instanceof Double d ? d : null;
        if (Objects.equals(current, previous)) {
            return null;
        }
        if (previous == null) {
            return MetroBundle.message("cell.diff.new", MetricValueFormat.format(metric, current, average));
        }
        if (current == null) {
            return MetroBundle.message("cell.diff.removed", MetricValueFormat.format(metric, previous, average));
        }
        final String change = changeText(metric, current, previous);
        return change == null
                ? MetroBundle.message("cell.diff.changed", MetricValueFormat.format(metric, current, average),
                MetricValueFormat.format(metric, previous, average))
                : MetroBundle.message("cell.diff.changed-by", MetricValueFormat.format(metric, current, average),
                MetricValueFormat.format(metric, previous, average), change);
    }

    /**
     * @return the change from the previous value to the current one with its sign, in percentage points for a ratio,
     * and how much it is relative to the previous value, as "+3 (+25%)"; for a change from 0, which has no relative
     * change, only the change. Null when a value is not finite or is at the saturation of the metric, shown as more
     * than it, and when the change is too small to show ("+0").
     */
    static @Nullable String changeText(@NotNull Metric metric, double current, double previous) {
        final Double saturation = metric.getSaturation();
        if (!Double.isFinite(current) || !Double.isFinite(previous)
                || saturation != null && (current >= saturation || previous >= saturation)) {
            return null;
        }
        final double delta = current - previous;
        final boolean ratio = metric.getAggregation() == Aggregation.RATIO;
        final String change = NumberTexts.formatDelta(delta, ratio);
        final String zero = NumberTexts.formatDelta(0, ratio);
        if (change.equals("+" + zero) || change.equals("-" + zero)) {
            return null;
        }
        if (previous == 0) {
            return change;
        }
        final double relative = delta / Math.abs(previous);
        final String sign = relative > 0 ? "+" : relative < 0 ? "-" : "";
        return change + " (" + sign + NumberTexts.format(Math.abs(relative), true) + ')';
    }

    // The platform names a cell by its text and the tooltip of its icon, which is not where the severity is
    @Override
    public AccessibleContext getAccessibleContext() {
        if (!(accessibleContext instanceof CellAccessibleContext)) {
            accessibleContext = new CellAccessibleContext();
        }
        return accessibleContext;
    }

    private final class CellAccessibleContext extends AccessibleSimpleColoredComponent {
        @Override
        public String getAccessibleName() {
            return cellName != null ? cellName : super.getAccessibleName();
        }

        // The tooltip of the cell: a second assessment of its thresholds and its text, too much for every paint
        @Override
        public String getAccessibleDescription() {
            if (describedTable instanceof ResultsTable results) {
                return results.cellTooltip(describedRow, describedColumn);
            }
            return describedTable instanceof ResultsFooter footer
                    ? footer.cellTooltip(describedRow, describedColumn) : super.getAccessibleDescription();
        }
    }

    private void customize(JTable table, @Nullable Object value, boolean selected, int row, int column) {
        final MetricRows model = (MetricRows) table.getModel();
        if (value instanceof String text) {
            customizeElement(table, model, text, selected, row, column);
        }
        if (metricInstance == null) {
            return;
        }
        setIcon(null);
        setTextAlign(SwingConstants.RIGHT);
        if (value instanceof Double current) {
            customizeValue(table, model, current, selected, row);
        } else if (value instanceof Pair<?, ?> pair) {
            customizeComparison(table, model, pair, selected, row);
        }
    }

    // A long name is cut at the start, with the whole name in the tooltip and the accessible name; the speed search
    // and the sort read the model, so they use the whole name
    private void customizeElement(JTable table, MetricRows model, String text, boolean selected, int row,
                                  int column) {
        final SimpleTextAttributes attributes = model.isTotalRow(row)
                ? SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES
                : SimpleTextAttributes.REGULAR_ATTRIBUTES;
        final Icon icon = model.getElementIcon(row);
        setIcon(icon);
        final String whole = model.getElementText(row, text);
        if (model.isSummaryRow(row)) {
            appendFragmentsForSpeedSearch(table, whole, attributes, selected, this);
            return;
        }
        final FontMetrics metrics = table.getFontMetrics(table.getFont());
        final String shown = LeftEllipsis.fit(whole, textWidth(cellWidth(table, column), icon), metrics::stringWidth);
        appendFragmentsForSpeedSearch(table, shown, attributes, selected, this);
        if (!shown.equals(whole)) {
            LiteralText.setToolTip(this, whole);
        }
        cellName = whole;
    }

    /**
     * The width of a cell without the spacing between cells, as in {@link JTable#getCellRect}, which is not called
     * because a JBTable asks for the row height there and renders a cell for it with this same renderer
     */
    static int cellWidth(JTable table, int column) {
        final TableColumnModel columns = table.getColumnModel();
        return columns.getColumn(column).getWidth() - columns.getColumnMargin();
    }

    // The width left for the text in a cell: what SimpleColoredComponent adds to the text for its preferred width
    private int textWidth(int cellWidth, @Nullable Icon icon) {
        final Insets ipad = getIpad();
        final Insets insets = getInsets();
        final Border border = getMyBorder();
        final Insets borderInsets = border == null ? new Insets(0, 0, 0, 0) : border.getBorderInsets(this);
        final int iconWidth = icon == null ? 0 : icon.getIconWidth() + getIconTextGap();
        return cellWidth - ipad.left - ipad.right - insets.left - insets.right - borderInsets.left
                - borderInsets.right - iconWidth;
    }

    // The Total and Average rows have no severity
    private void customizeValue(JTable table, MetricRows model, Double value, boolean selected, int row) {
        if (!model.isSummaryRow(row)) {
            showSeverity(value);
        }
        final SimpleTextAttributes attributes = model.isTotalRow(row)
                ? SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES
                : SimpleTextAttributes.REGULAR_ATTRIBUTES;
        appendFragmentsForSpeedSearch(table,
                MetricValueFormat.format(metricInstance.getMetric(), value, model.isAverageRow(row)),
                attributes, selected, this);
    }

    // The current and the previous value joined by "/", or the only one when they are equal; the colour and, for a new
    // or removed element, the marker are the change
    private void customizeComparison(JTable table, MetricRows model, Pair<?, ?> pair, boolean selected,
                                     int row) {
        final Double current = pair.getFirst() instanceof Double d ? d : null;
        final Double previous = pair.getSecond() instanceof Double d ? d : null;
        if (!model.isSummaryRow(row)) {
            showSeverity(current);
        }
        final String text = comparisonText(metricInstance.getMetric(), current, previous, model.isAverageRow(row));
        final ColorKey changeColor = changeColor(current, previous);
        final Color background = changeColor == null ? null
                : EditorColorsManager.getInstance().getGlobalScheme().getColor(changeColor);
        final int style = model.isTotalRow(row) ? SimpleTextAttributes.STYLE_BOLD : -1;
        // A selected cell keeps the colours of the selection
        final Color shown = selected ? null : background;
        final SimpleTextAttributes attributes =
                SimpleTextAttributes.REGULAR_ATTRIBUTES.derive(style,
                        shown == null ? null : readableOn(shown), shown, null);
        // The background of the whole cell: the renderer is not opaque, and SimpleColoredComponent paints the
        // background of a fragment only for an opaque one
        if (shown != null) {
            setBackground(shown);
        }
        appendFragmentsForSpeedSearch(table, text, attributes, selected, this);
    }

    /**
     * @return black or white, whichever has more contrast on the background, which comes from the editor colour
     * scheme and may be any colour in a custom one
     */
    static @NotNull Color readableOn(@NotNull Color background) {
        return contrast(Color.BLACK, background) >= contrast(Color.WHITE, background) ? Color.BLACK : Color.WHITE;
    }

    // The WCAG contrast ratio, from 1 to 21
    static double contrast(@NotNull Color first, @NotNull Color second) {
        final double a = luminance(first);
        final double b = luminance(second);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    private static double luminance(Color color) {
        return 0.2126 * linear(color.getRed()) + 0.7152 * linear(color.getGreen()) + 0.0722 * linear(color.getBlue());
    }

    private static double linear(int channel) {
        final double c = channel / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** @return the current and the previous value joined by "/", or the only one when they are equal */
    static @NotNull String comparisonText(@NotNull Metric metric, @Nullable Double current, @Nullable Double previous,
                                          boolean average) {
        if (Objects.equals(current, previous)) {
            return MetricValueFormat.format(metric, current, average);
        }
        if (previous == null) {
            return NEW_MARK + MetricValueFormat.format(metric, current, average);
        }
        if (current == null) {
            return REMOVED_MARK + MetricValueFormat.format(metric, previous, average);
        }
        return MetricValueFormat.format(metric, current, average) + '/'
                + MetricValueFormat.format(metric, previous, average);
    }

    /** @return the text of the value of a metric cell, with or without a comparison; empty for no value */
    static @NotNull String valueText(@NotNull Metric metric, @Nullable Object value, boolean average) {
        if (value instanceof Pair<?, ?> pair) {
            return comparisonText(metric, pair.getFirst() instanceof Double d ? d : null,
                    pair.getSecond() instanceof Double d ? d : null, average);
        }
        return value instanceof Double current ? MetricValueFormat.format(metric, current, average) : "";
    }

    private static @Nullable ColorKey changeColor(@Nullable Double current, @Nullable Double previous) {
        if (Objects.equals(current, previous)) {
            return null;
        }
        if (previous == null) {
            return EditorColors.ADDED_LINES_COLOR;
        }
        return current == null ? EditorColors.DELETED_LINES_COLOR : EditorColors.MODIFIED_LINES_COLOR;
    }

    private void showSeverity(@Nullable Double value) {
        assessment = ThresholdResolver.assess(metricInstance, value);
        setIcon(switch (assessment.severity()) {
            case WARNING -> AllIcons.General.Warning;
            case ERROR -> AllIcons.General.Error;
            case NONE, OK -> null;
        });
    }
}
