package stau.metro.ui.charts;

import com.intellij.charts.core.ChartPage;
import com.intellij.charts.core.ChartPlotPanel;
import com.intellij.charts.core.axes.settings.AxesSettings;
import com.intellij.charts.core.settings.ChartSettings;
import com.intellij.charts.settings.SeriesSettingsPanel;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.util.Disposer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.letsPlot.commons.geometry.DoubleVector;
import org.jetbrains.letsPlot.core.spec.config.PlotConfig;
import org.jetbrains.letsPlot.core.util.MonolithicCommon;
import org.jetbrains.letsPlot.core.util.sizing.SizingPolicy;
import stau.metro.i18n.MetroBundle;

import javax.swing.*;
import java.util.List;
import java.util.Map;

/**
 * The only class that touches {@code intellij.charts} and lets-plot: turns a spec into a Swing component. When
 * lets-plot rejects the spec, the tab shows the reason instead of the chart and the log gets the details.
 * <p>
 * {@code ChartPage.createPlot} takes a processed spec, and lets-plot offers no stable API to process a raw one:
 * {@code MonolithicCommon}, {@code PlotConfig}, {@code DoubleVector} and {@code SizingPolicy} are implementation
 * classes of lets-plot, which the IDE may update with any release. Their use stays here, in the optional charts
 * module, so a change can break the charts but never the rest of the plugin: an incompatible lets-plot (a
 * {@link LinkageError}) is reported like a rejected spec, {@code verifyPlugin} flags it as a compatibility problem,
 * and the tests have lets-plot build every kind of plot of the charts on each platform line.
 */
public final class PlotRenderer {

    private static final Logger LOG = Logger.getInstance(PlotRenderer.class);
    private static final double CHECK_WIDTH = 600;
    private static final double CHECK_HEIGHT = 400;

    private PlotRenderer() {
    }

    public static @NotNull JComponent render(@NotNull Map<String, Object> spec, @NotNull Disposable parent) {
        try {
            final Map<String, Object> processed = MonolithicCommon.INSTANCE.processRawSpecs(spec, false);
            if (PlotConfig.Companion.isFailure(processed)) {
                return failed(PlotConfig.Companion.getErrorMessage(processed), null);
            }
            final ChartPage page = new ChartPage(new ChartSettings(new AxesSettings(), List.of()),
                    SeriesSettingsPanel.Mode.WITHOUT_COLUMNS_LIST);
            Disposer.register(parent, page);
            final ChartPlotPanel panel = page.createPlot(processed);
            Disposer.register(parent, panel::dispose);
            return panel;
        } catch (RuntimeException | LinkageError e) {
            return failed(e.toString(), e);
        }
    }

    /**
     * Builds the plot without Swing, which also finds the errors lets-plot only reports when drawing.
     *
     * @return null if the spec can be drawn, otherwise the reason
     */
    static @Nullable String validate(@NotNull Map<String, Object> spec) {
        try {
            final Map<String, Object> processed = MonolithicCommon.INSTANCE.processRawSpecs(spec, false);
            if (PlotConfig.Companion.isFailure(processed)) {
                return PlotConfig.Companion.getErrorMessage(processed);
            }
            final Object result = MonolithicCommon.INSTANCE.buildPlotsFromProcessedSpecs(processed,
                    new DoubleVector(CHECK_WIDTH, CHECK_HEIGHT), SizingPolicy.Companion.fixed(CHECK_WIDTH, CHECK_HEIGHT));
            return result instanceof MonolithicCommon.PlotsBuildResult.Error error ? error.getError() : null;
        } catch (RuntimeException | LinkageError e) {
            return e.toString();
        }
    }

    private static JComponent failed(@NotNull String reason, @Nullable Throwable error) {
        LOG.warn("Stau Metro chart could not be drawn: " + reason, error);
        return ChartTab.message(MetroBundle.message("charts.render.failed", reason));
    }
}
