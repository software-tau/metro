package stau.metro.ui.thresholds;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import com.intellij.ui.components.JBLabel;
import stau.metro.ui.WrappingLabel;
import com.intellij.util.Alarm;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;
import org.jetbrains.annotations.TestOnly;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsResult;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.ThresholdResolver;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartsProvider;

import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.Map;

/// What the thresholds of a metric would flag in a run: how many elements cross the warning and the error limits,
/// and, where the IDE has charts, a small histogram of the values with a line at each limit. It follows the edits:
/// the counts at once, the histogram a moment after the last one.
///
/// The values are those of the whole run of the level, not of the rows a table shows (a table that shows only the
/// warnings would leave out the values under the thresholds, the ones a new threshold is chosen among). Without a run
/// the space of the histogram tells so; without charts there is no histogram, but the counts stay.
final class ThresholdPreview extends JPanel {

    private static final int REBUILD_DELAY_MILLIS = 150;
    private static final int HISTOGRAM_HEIGHT = 170;

    private final @Nullable MetricsResult run;
    private final @Nullable Disposable parent;
    private final @Nullable Alarm alarm;
    private final JBLabel warningCount = new JBLabel();
    private final JBLabel errorCount = new JBLabel();
    private final JPanel hole = new JPanel(new BorderLayout());
    private @Nullable Disposable histogramLife;
    private @Nullable MetricInstance instance;
    private @Nullable @Nls String notice;
    // The values of the metric shown, by element, the same for every edit of its thresholds; none without a run
    private Map<String, Double> values = Map.of();

    /// @param run    the run to preview on, or `null` when there is none
    /// @param parent what the histograms are disposed with; only needed with a run
    ThresholdPreview(final @Nullable MetricsResult run, final @Nullable Disposable parent) {
        super(new BorderLayout(0, JBUI.scale(4)));
        this.run = run;
        this.parent = parent;
        alarm = run == null || parent == null ? null : new Alarm(Alarm.ThreadToUse.SWING_THREAD, parent);
        final JPanel counts = new JPanel();
        counts.setLayout(new BoxLayout(counts, BoxLayout.Y_AXIS));
        counts.add(warningCount);
        counts.add(errorCount);
        add(counts, BorderLayout.NORTH);
        // without a run, the sentence that stands in its place sets the height
        hole.setPreferredSize(run == null ? null : JBUI.size(0, HISTOGRAM_HEIGHT));
        add(hole, BorderLayout.CENTER);
        update(true);
    }

    /// The metric whose thresholds are shown; `null` for none.
    ///
    /// @param text what to tell instead of the preview, or `null` for the preview
    void show(final @Nullable MetricInstance shown, final @Nullable @Nls String text) {
        instance = shown;
        notice = text;
        values = shown == null || run == null ? Map.of() : run.getValuesByElement(shown.getMetric());
        update(true);
    }

    /// The thresholds of the metric shown changed.
    void thresholdsChanged() {
        update(false);
    }

    private void update(final boolean histogramNow) {
        if (instance == null) {
            showCounts(null);
            showText(null);
        } else if (notice != null) {
            showCounts(null);
            showText(notice);
        } else if (run == null) {
            showCounts(null);
            showText(MetroBundle.message("threshold.preview.no-run"));
        } else {
            if (values.isEmpty()) {
                showCounts(null);
                showText(MetroBundle.message("threshold.preview.no-values"));
            } else {
                showCounts(ThresholdCounts.of(ThresholdResolver.effectiveLimits(instance), values.values()));
                updateHistogram(histogramNow);
            }
        }
        revalidate();
        repaint();
    }

    private void updateHistogram(final boolean now) {
        if (ChartsProvider.getInstance() == null) {
            clearHole();
            hole.setVisible(false);
        } else if (now || alarm == null) {
            rebuildHistogram();
        } else {
            alarm.cancelAllRequests();
            alarm.addRequest(this::rebuildHistogram, REBUILD_DELAY_MILLIS);
        }
    }

    private void showCounts(final @Nullable ThresholdCounts counts) {
        warningCount.setVisible(counts != null);
        errorCount.setVisible(counts != null);
        if (counts != null) {
            warningCount.setText(counts.hasWarning()
                    ? countText("threshold.preview.count.warning", counts.warning(), counts.total())
                    : MetroBundle.message("threshold.preview.none.warning"));
            errorCount.setText(counts.hasError()
                    ? countText("threshold.preview.count.error", counts.error(), counts.total())
                    : MetroBundle.message("threshold.preview.none.error"));
        }
    }

    // The formatted numbers are shown; the plain ones choose the singular or the plural
    private static @Nls String countText(final @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String key,
                                         final int count, final int total) {
        return MetroBundle.message(key, NumberTexts.formatCount(count), NumberTexts.formatCount(total), count, total);
    }

    private void showText(final @Nullable String text) {
        clearHole();
        hole.setVisible(text != null);
        if (text != null) {
            // a sentence that wraps: on one line it set the minimum width of the panels that hold the preview. In the
            // place of the histogram it is centred; without a run it is a note under the fields, and starts as they do
            final WrappingLabel label = new WrappingLabel(text, run != null);
            label.setForeground(UIUtil.getContextHelpForeground());
            hole.add(label, BorderLayout.CENTER);
        }
    }

    private void clearHole() {
        if (histogramLife != null) {
            Disposer.dispose(histogramLife);
            histogramLife = null;
        }
        hole.removeAll();
    }

    private void rebuildHistogram() {
        final ChartsProvider charts = ChartsProvider.getInstance();
        if (instance == null || run == null || parent == null || charts == null) {
            return;
        }
        final List<Limit> limits = ThresholdResolver.effectiveLimits(instance);
        final ChartData data = ChartData.ofValues(instance.getMetric(), limits, values);
        clearHole();
        histogramLife = Disposer.newDisposable(parent, "StauMetro.ThresholdHistogram");
        hole.add(charts.createHistogram(data, histogramLife), BorderLayout.CENTER);
        hole.setVisible(true);
        hole.revalidate();
        hole.repaint();
    }

    @TestOnly
    @Nullable String warningCountText() {
        return warningCount.isVisible() ? warningCount.getText() : null;
    }

    @TestOnly
    @Nullable String errorCountText() {
        return errorCount.isVisible() ? errorCount.getText() : null;
    }

    /// The text that stands in the place of the histogram, or `null` when the space shows the histogram or nothing.
    @TestOnly
    @Nullable String holeText() {
        return hole.isVisible() && histogramLife == null && hole.getComponentCount() == 1
                && hole.getComponent(0) instanceof WrappingLabel label ? label.getPlainText() : null;
    }

    /// Draws the histogram now instead of after the delay.
    @TestOnly
    void flushHistogram() {
        if (alarm != null) {
            alarm.cancelAllRequests();
        }
        if (instance != null && !values.isEmpty()) {
            updateHistogram(true);
        }
    }

    @TestOnly
    boolean isHistogramShown() {
        return histogramLife != null && hole.isVisible();
    }
}
