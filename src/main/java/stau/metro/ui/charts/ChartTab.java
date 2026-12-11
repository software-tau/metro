package stau.metro.ui.charts;

import com.intellij.openapi.Disposable;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.ui.WrappingLabel;

import javax.swing.*;
import java.awt.*;
import java.util.List;

/**
 * Content of one tab of the charts dialog: the sentences with its main conclusions above a chart or a table. Built
 * again when the IDE theme changes.
 */
interface ChartTab {

    @NotNull ChartKind kind();

    @NotNull JComponent build(@NotNull Disposable parent);

    /**
     * @return whether the tab draws the values on an axis whose scale the dialog chooses, linear or logarithmic: the
     * distribution and the cumulative distribution
     */
    default boolean usesValueScale() {
        return false;
    }

    /**
     * @param scale the scale of the value axis, which only a tab that {@link #usesValueScale() uses it} heeds
     */
    default @NotNull JComponent build(@NotNull Disposable parent, @NotNull ValueScale scale) {
        return build(parent);
    }

    /**
     * @param scale the scale of the value axis, as in {@link #build(Disposable, ValueScale)}
     */
    default @Nullable ChartExport export(@NotNull ValueScale scale) {
        return export();
    }

    /**
     * @return whether the tab has a chart the dialog can write to a file: not a table, nor an empty chart
     */
    default boolean exportable() {
        return false;
    }

    /**
     * @return the chart of the tab as it is shown, for the dialog to write to a file; null when there is none yet:
     * the tab is not {@link #exportable}, or its map is not counted
     */
    default @Nullable ChartExport export() {
        return null;
    }

    static @NotNull JComponent withSummary(@NotNull List<String> lines, @NotNull JComponent content) {
        final JPanel summary = new JPanel();
        summary.setLayout(new BoxLayout(summary, BoxLayout.Y_AXIS));
        summary.setBorder(JBUI.Borders.empty(8, 8, 4, 8));
        // sentences that wrap: on one line, the longest set the minimum width of the dialog
        for (String line : lines) {
            final WrappingLabel label = new WrappingLabel(line, false);
            label.setAlignmentX(Component.LEFT_ALIGNMENT);
            summary.add(label);
        }
        final JPanel panel = new JPanel(new BorderLayout());
        panel.add(summary, BorderLayout.NORTH);
        panel.add(content, BorderLayout.CENTER);
        return panel;
    }

    static @NotNull JComponent message(@NotNull @Nls String text) {
        final JBLabel label = new JBLabel(text, SwingConstants.CENTER);
        label.setForeground(UIUtil.getContextHelpForeground());
        return label;
    }
}
