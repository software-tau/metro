package stau.metro.ui.charts;

import com.intellij.openapi.Disposable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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

    CumulativeTab(@NotNull ChartData data) {
        this.data = data;
        ecdf = Ecdf.of(data.elements());
    }

    @Override
    public @NotNull ChartKind kind() {
        return ChartKind.CUMULATIVE;
    }

    @Override
    public @NotNull JComponent build(@NotNull Disposable parent) {
        if (ecdf == null) {
            return ChartTab.message(MetroBundle.message("charts.empty"));
        }
        return ChartTab.withSummary(summary(), PlotRenderer.render(EcdfSpec.build(data, ecdf), parent));
    }

    @Override
    public boolean exportable() {
        return ecdf != null;
    }

    @Override
    public @Nullable ChartExport export() {
        return ecdf == null ? null : ChartExport.plot(EcdfSpec.build(data, ecdf));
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
