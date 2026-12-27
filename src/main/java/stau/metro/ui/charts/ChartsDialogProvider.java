package stau.metro.ui.charts;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.hotspots.HotSpotTrend;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartSource;
import stau.metro.ui.results.ChartsProvider;
import stau.metro.ui.results.EvolutionData;

import javax.swing.*;
import java.util.function.Predicate;

/**
 * The charts of the results, registered by the charts modules of the plugin ({@code stau.metro.charts.platform.xml}
 * and {@code stau.metro.charts.plugin.xml}), which load only in an IDE with the charts module.
 */
public final class ChartsDialogProvider implements ChartsProvider {

    @Override
    public boolean hasCharts(@NotNull Metric metric, boolean hasSnapshot) {
        return !ChartKind.available(metric, hasSnapshot).isEmpty();
    }

    @Override
    public @NotNull DialogWrapper createDialog(@NotNull Project project, @NotNull ChartSource source,
                                               @NotNull Predicate<String> navigator) {
        return new ChartsDialog(project, source, navigator);
    }

    @Override
    public @NotNull DialogWrapper createEvolutionDialog(@NotNull Project project, @NotNull EvolutionData data) {
        return new EvolutionDialog<>(project, new ColumnEvolution(data));
    }

    @Override
    public @NotNull DialogWrapper createHotSpotEvolutionDialog(@NotNull Project project,
                                                               @NotNull HotSpotTrend trend) {
        return new EvolutionDialog<>(project, new HotSpotEvolution(trend));
    }

    @Override
    public @NotNull JComponent createHistogram(@NotNull ChartData data, @NotNull Disposable parent) {
        final Binning.Result bins = Binning.of(data.elements(), data.limits(), data.isRatio());
        if (bins.bins().isEmpty()) {
            return ChartTab.message(MetroBundle.message("charts.empty"));
        }
        // The threshold editor that shows it is a modal dialog
        return DescribedChart.of(ChartTab.nameOf(ChartKind.DISTRIBUTION, data.metric()),
                HistogramSpec.build(data, bins, true), spec -> PlotRenderer.renderInModalDialog(spec, parent));
    }
}
