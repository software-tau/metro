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
 * Which share of the elements is below a value?
 */
final class CumulativeTab implements ChartTab {

    private final ChartData data;
    private final @Nullable Ecdf ecdf;
    private @Nullable Ecdf logEcdf;

    CumulativeTab(@NotNull ChartData data) {
        this.data = data;
        ecdf = Ecdf.of(data.elements());
    }

    @Override
    public @NotNull ChartKind kind() {
        return ChartKind.CUMULATIVE;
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
        final Ecdf shown = ecdfOn(scale);
        if (shown == null) {
            return ChartTab.message(MetroBundle.message("charts.empty"));
        }
        return ChartTab.withSummary(summary(), PlotRenderer.render(EcdfSpec.build(data, shown, scale), parent));
    }

    // The distribution of the values, or of their positions on a logarithmic scale, which are as many and as ordered
    private @Nullable Ecdf ecdfOn(@NotNull ValueScale scale) {
        if (!scale.isLog()) {
            return ecdf;
        }
        if (logEcdf == null) {
            logEcdf = Ecdf.of(scale.apply(data).elements());
        }
        return logEcdf;
    }

    @Override
    public boolean exportable() {
        return ecdf != null;
    }

    @Override
    public @Nullable ChartExport export() {
        return export(ValueScale.LINEAR);
    }

    @Override
    public @Nullable ChartExport export(@NotNull ValueScale scale) {
        final Ecdf shown = ecdfOn(scale);
        return shown == null ? null : ChartExport.plot(EcdfSpec.build(data, shown, scale));
    }

    @NotNull List<String> summary() {
        if (ecdf == null) {
            return List.of();
        }
        final boolean percent = data.isRatio();
        return List.of(MetroBundle.message("charts.cumulative.summary",
                NumberTexts.format(ecdf.quantile(0.5), percent), NumberTexts.format(ecdf.quantile(0.9), percent),
                NumberTexts.format(ecdf.max(), percent)));
    }
}
