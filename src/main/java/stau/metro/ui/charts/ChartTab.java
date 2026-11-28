package stau.metro.ui.charts;

import com.intellij.openapi.Disposable;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;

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

    static @NotNull JComponent withSummary(@NotNull List<String> lines, @NotNull JComponent content) {
        final JPanel summary = new JPanel();
        summary.setLayout(new BoxLayout(summary, BoxLayout.Y_AXIS));
        summary.setBorder(JBUI.Borders.empty(8, 8, 4, 8));
        for (String line : lines) {
            summary.add(new JBLabel(line));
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
