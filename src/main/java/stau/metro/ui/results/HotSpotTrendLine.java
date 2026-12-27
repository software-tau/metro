package stau.metro.ui.results;

import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.hotspots.HotSpotTrend;
import stau.metro.hotspots.HotSpotTrendTexts;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.LiteralText;

import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.event.ActionListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/// How the hot spots go, beside their count in the Summary: a [Sparkline] of the last runs and the difference with the
/// one before, "12 fewer than 25 Dec". It is a link to the chart of their evolution where there is one, and a plain
/// text without the charts. When every earlier run was measured in another way it says that they are not comparable, and
/// its tooltip why: without it, the difference would go away after an update of the plugin and nothing would say so.
/// With no earlier run there is nothing.
final class HotSpotTrendLine {

    private final JPanel component = new JPanel(new BorderLayout());
    private final JBLabel label = new JBLabel();
    private final ActionLink link = new ActionLink("", (ActionListener) e -> open());
    private @Nullable HotSpotTrend trend = null;
    private @Nullable Consumer<HotSpotTrend> chart = null;
    private @Nullable Icon drawing = null;
    private IntSupplier rows = () -> 1;

    HotSpotTrendLine() {
        component.setVisible(false);
    }

    /// Puts it in the row. When the drawing costs another row, the line leaves it out and keeps its words, which say
    /// more than a line without an axis; the chart has it.
    ///
    /// @param whole what the row is in, or the row itself
    /// @param rows  in how many rows that goes now
    void addTo(@NotNull WrappingRow row, @NotNull JComponent whole, @NotNull IntSupplier rows) {
        row.add(component);
        this.rows = rows;
        whole.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                fit();
            }
        });
    }

    /// @param trend the hot spots of the last runs, null while they are not known
    /// @param chart shows their evolution, null when there are no charts
    void show(@Nullable HotSpotTrend trend, @Nullable Consumer<HotSpotTrend> chart) {
        this.trend = trend;
        this.chart = chart;
        drawing = null;
        component.removeAll();
        if (trend != null && trend.isComparable()) {
            showDifference(trend, chart != null);
        } else if (trend != null && trend.hasOnlyRunsLeftOut()) {
            showNotComparable(trend);
        }
        component.setVisible(component.getComponentCount() > 0);
        fit();
        component.revalidate();
        component.repaint();
    }

    private void showDifference(HotSpotTrend trend, boolean opens) {
        final String words = HotSpotTrendTexts.difference(trend);
        final String name = MetroBundle.message("summary.trend.accessible.name", words);
        final List<String> tooltip = new ArrayList<>(HotSpotTrendTexts.explanation(trend));
        tooltip.add(0, name);
        if (opens) {
            tooltip.add(MetroBundle.message("summary.trend.open"));
        }
        drawing = new Sparkline(trend.points().stream().map(HotSpotTrend.Point::total).toList());
        showContent(opens ? link : label, words, name, tooltip);
    }

    private void showNotComparable(HotSpotTrend trend) {
        final String words = MetroBundle.message("summary.trend.not-comparable");
        final List<String> tooltip = new ArrayList<>(HotSpotTrendTexts.notComparable(trend));
        tooltip.add(0, words);
        showContent(label, words, words, tooltip);
    }

    private void showContent(JComponent content, @Nls String words, @Nls String name, List<String> tooltip) {
        link.setText(words);
        label.setText(words);
        LiteralText.setToolTip(content, tooltip);
        content.getAccessibleContext().setAccessibleName(name);
        component.add(content, BorderLayout.CENTER);
    }

    /// @return what it shows; null when it shows nothing
    @Nullable HotSpotTrend shown() {
        return component.isVisible() ? trend : null;
    }

    private void open() {
        if (trend != null && chart != null) {
            chart.accept(trend);
        }
    }

    /// Shows its drawing when that takes no other row: for when something else of the row changes.
    void fit() {
        setDrawing(null);
        if (drawing == null || !component.isVisible()) {
            return;
        }
        final int without = rows.getAsInt();
        setDrawing(drawing);
        if (rows.getAsInt() > without) {
            setDrawing(null);
        }
    }

    private void setDrawing(@Nullable Icon icon) {
        if (icon == null) {
            link.setIcon(null);
        } else {
            link.setIcon(icon, false);
        }
        label.setIcon(icon);
    }

    @NotNull JPanel component() {
        return component;
    }

    @NotNull ActionLink link() {
        return link;
    }

    @NotNull JBLabel label() {
        return label;
    }
}
