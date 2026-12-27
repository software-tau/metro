package stau.metro.ui.charts;

import com.intellij.openapi.Disposable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.ui.ImageExport;
import stau.metro.ui.results.ChartData;

import javax.swing.*;
import java.util.List;

/**
 * How are the values distributed, and how many cross a threshold?
 */
final class DistributionTab implements ChartTab {

    private final ChartData data;
    private final Binning.Result bins;
    private @Nullable Binning.Result logBins;

    DistributionTab(@NotNull ChartData data) {
        this.data = data;
        bins = Binning.of(data.elements(), data.limits(), data.isRatio());
    }

    @Override
    public @NotNull ChartKind kind() {
        return ChartKind.DISTRIBUTION;
    }

    @Override
    public boolean usesValueScale() {
        return true;
    }

    @Override
    public @NotNull JComponent build(@NotNull Disposable parent) {
        return build(parent, ValueScale.LINEAR);
    }

    @Override
    public @NotNull JComponent build(@NotNull Disposable parent, @NotNull ValueScale scale) {
        if (bins.bins().isEmpty()) {
            return ChartTab.message(MetroBundle.message("charts.empty"));
        }
        return ChartTab.withSummary(summary(),
                ChartTab.chart(kind(), data.metric(), HistogramSpec.build(data, binsOn(scale), scale), parent));
    }

    // The bars of the values, or of their positions on a logarithmic scale, which are never one per whole value
    private @NotNull Binning.Result binsOn(@NotNull ValueScale scale) {
        if (!scale.isLog()) {
            return bins;
        }
        if (logBins == null) {
            final ChartData positions = scale.apply(data);
            logBins = Binning.of(positions.elements(), positions.limits(), data.isRatio(), true);
        }
        return logBins;
    }

    @Override
    public boolean exportable() {
        return !bins.bins().isEmpty();
    }

    @Override
    public @Nullable ImageExport export() {
        return export(ValueScale.LINEAR);
    }

    @Override
    public @Nullable ImageExport export(@NotNull ValueScale scale) {
        return bins.bins().isEmpty() ? null : new PlotExport(HistogramSpec.build(data, binsOn(scale), scale));
    }

    @Override
    public boolean tellsCount() {
        return !bins.bins().isEmpty();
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
