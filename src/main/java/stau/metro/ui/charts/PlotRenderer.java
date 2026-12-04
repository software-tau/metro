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
import org.jetbrains.letsPlot.awt.canvas.FontManager;
import org.jetbrains.letsPlot.awt.plot.PlotImageExport;
import org.jetbrains.letsPlot.awt.plot.swing.SwingPlotPanel;
import org.jetbrains.letsPlot.commons.geometry.DoubleVector;
import org.jetbrains.letsPlot.core.spec.config.PlotConfig;
import org.jetbrains.letsPlot.core.util.MonolithicCommon;
import org.jetbrains.letsPlot.core.util.PlotExportCommon;
import org.jetbrains.letsPlot.core.util.PlotSvgExport;
import org.jetbrains.letsPlot.core.util.sizing.SizingPolicy;
import stau.metro.i18n.MetroBundle;

import javax.swing.*;
import kotlin.Unit;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * The only class that touches {@code intellij.charts} and lets-plot: turns a spec into a Swing component, an SVG
 * document or a PNG image. When lets-plot rejects the spec, the tab shows the reason instead of the chart, the export
 * fails with it, and the log gets the details.
 * <p>
 * {@code ChartPage.createPlot} takes a processed spec, and lets-plot offers no stable API to process a raw one:
 * {@code MonolithicCommon}, {@code PlotConfig}, {@code DoubleVector}, {@code SizingPolicy}, {@code PlotSvgExport},
 * {@code PlotImageExport} and {@code SwingPlotPanel} are implementation classes of lets-plot, which the IDE may update
 * with any release. Their use stays here, in the optional charts module, so a change can break the charts but never
 * the rest of the plugin: an incompatible lets-plot (a {@link LinkageError}) is reported like a rejected spec,
 * {@code verifyPlugin} flags it as a compatibility problem, and the tests have lets-plot build every kind of plot of the charts on each platform line.
 */
public final class PlotRenderer {

    private static final Logger LOG = Logger.getInstance(PlotRenderer.class);
    private static final double CHECK_WIDTH = 600;
    private static final double CHECK_HEIGHT = 400;
    // The delay lets-plot waits after a resize before it draws the plot again, as in its own Swing panels
    private static final int REPAINT_DELAY = 300;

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
     * Turns a spec into the plain Swing panel of lets-plot, for a modal dialog. The panel of {@code intellij.charts}
     * ({@link #render}) builds its plot in a coroutine of the EDT that, from 2026.3 on, only runs outside modal
     * dialogs: in one it stays empty. The panel of lets-plot builds the plot in the Swing event queue, which also runs
     * there; it has the tooltips but not the toolbar of the charts.
     */
    public static @NotNull JComponent renderInModalDialog(@NotNull Map<String, Object> spec,
                                                          @NotNull Disposable parent) {
        try {
            final Map<String, Object> processed = MonolithicCommon.INSTANCE.processRawSpecs(spec, false);
            if (PlotConfig.Companion.isFailure(processed)) {
                return failed(PlotConfig.Companion.getErrorMessage(processed), null);
            }
            final SwingPlotPanel panel = new SwingPlotPanel(processed, false, false, REPAINT_DELAY, messages -> {
                messages.forEach(message -> LOG.info("Stau Metro chart: " + message));
                return Unit.INSTANCE;
            });
            panel.setOpaque(false);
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

    /**
     * Writes the plot as an SVG document of the given size, from the same spec the tab draws.
     *
     * @throws IOException when lets-plot rejects the spec or cannot build the image
     */
    static @NotNull String svg(@NotNull Map<String, Object> spec, double width, double height) throws IOException {
        reject(spec);
        try {
            return PlotSvgExport.INSTANCE.buildSvgImageFromRawSpecs(spec, new DoubleVector(width, height),
                    PlotExportCommon.SizeUnit.PX);
        } catch (RuntimeException | LinkageError e) {
            throw new IOException(e.toString(), e);
        }
    }

    /**
     * Writes the plot as a PNG image of {@code width} × {@code height} points, drawn at {@code scale} times that
     * number of pixels.
     *
     * @throws IOException when lets-plot rejects the spec or cannot build the image
     */
    static byte @NotNull [] png(@NotNull Map<String, Object> spec, double width, double height, int scale)
            throws IOException {
        reject(spec);
        try {
            return PlotImageExport.INSTANCE.buildImageFromRawSpecs(spec, PlotImageExport.Format.PNG.INSTANCE, scale,
                    null, new DoubleVector(width, height), PlotExportCommon.SizeUnit.PX,
                    new FontManager()).getBytes();
        } catch (RuntimeException | LinkageError e) {
            throw new IOException(e.toString(), e);
        }
    }

    // lets-plot writes the reason into the image of a spec it cannot draw: the file would hold an error, not a chart
    private static void reject(Map<String, Object> spec) throws IOException {
        final String reason = validate(spec);
        if (reason != null) {
            throw new IOException(reason);
        }
    }

    private static JComponent failed(@NotNull String reason, @Nullable Throwable error) {
        LOG.warn("Stau Metro chart could not be drawn: " + reason, error);
        return ChartTab.message(MetroBundle.message("charts.render.failed", reason));
    }
}
