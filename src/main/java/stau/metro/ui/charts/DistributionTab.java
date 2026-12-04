package stau.metro.ui.charts;

import com.intellij.openapi.Disposable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.ui.results.ChartData;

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

    @Override
    public boolean exportable() {
        return !bins.bins().isEmpty();
    }

    @Override
    public @Nullable ChartExport export() {
        return bins.bins().isEmpty() ? null : ChartExport.plot(HistogramSpec.build(data, bins));
    }

    @NotNull List<String> summary() {
        final String elements = ChartTexts.elements(data.metric().getLevel());
        final String count = NumberTexts.formatCount(data.valued().size());
        if (!data.hasThresholds()) {
            return List.of(MetroBundle.message("charts.distribution.summary", elements, count));
        }
        final ZoneCounts zones = ZoneCounts.current(data);
        return List.of(MetroBundle.message("charts.distribution.summary.zones", elements, count,
                NumberTexts.formatCount(zones.ok()), NumberTexts.formatCount(zones.warning()),
                NumberTexts.formatCount(zones.error())));
    }
}
