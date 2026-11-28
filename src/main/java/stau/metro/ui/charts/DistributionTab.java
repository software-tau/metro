package stau.metro.ui.charts;

import com.intellij.openapi.Disposable;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

import javax.swing.*;
import java.util.List;

/**
 * How are the values distributed, and how many cross a threshold?
 */
final class DistributionTab implements ChartTab {

    private final ChartData data;
    private final Binning.Result bins;

    DistributionTab(@NotNull ChartData data) {
        this.data = data;
        bins = Binning.of(data.elements(), data.limits(), data.isRatio());
    }

    @Override
    public @NotNull ChartKind kind() {
        return ChartKind.DISTRIBUTION;
    }

    @Override
    public @NotNull JComponent build(@NotNull Disposable parent) {
        if (bins.bins().isEmpty()) {
            return ChartTab.message(MetroBundle.message("charts.empty"));
        }
        return ChartTab.withSummary(summary(), PlotRenderer.render(HistogramSpec.build(data, bins), parent));
    }

    @NotNull List<String> summary() {
        final String elements = ChartTexts.elements(data.metric().getLevel());
        final String count = AxisTicks.formatCount(data.valued().size());
        if (!data.hasThresholds()) {
            return List.of(MetroBundle.message("charts.distribution.summary", elements, count));
        }
        final ZoneCounts zones = data.currentZones();
        return List.of(MetroBundle.message("charts.distribution.summary.zones", elements, count,
                AxisTicks.formatCount(zones.ok()), AxisTicks.formatCount(zones.warning()),
                AxisTicks.formatCount(zones.error())));
    }
}
