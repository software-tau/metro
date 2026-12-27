package stau.metro.ui.charts;

import com.intellij.openapi.Disposable;
import com.intellij.ui.ScrollPaneFactory;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.ui.results.ChartData;

import javax.swing.*;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Which elements add up to most of the total? Only for count metrics.
 */
final class ConcentrationTab implements ChartTab {

    private final ChartData data;
    private final Concentration concentration;
    private final Predicate<String> navigator;

    ConcentrationTab(@NotNull ChartData data, @NotNull Predicate<String> navigator) {
        this.data = data;
        this.navigator = navigator;
        concentration = Concentration.of(data.elements());
    }

    @Override
    public @NotNull ChartKind kind() {
        return ChartKind.CONCENTRATION;
    }

    @Override
    public @NotNull JComponent build(@NotNull Disposable parent) {
        if (concentration.rows().isEmpty()) {
            return ChartTab.message(concentration.valuedCount() == 0
                    ? MetroBundle.message("charts.empty")
                    : MetroBundle.message("charts.concentration.all.zero",
                            NumberTexts.formatCount(concentration.valuedCount())));
        }
        final List<RankingRow> rows = new ArrayList<>(concentration.rows().size());
        final Map<String, String> shown = data.shownNames();
        for (Concentration.Row row : concentration.rows()) {
            rows.add(new RankingRow(row.name(), shown.getOrDefault(row.name(), row.name()), row.value(), row.zone(),
                    List.of(NumberTexts.format(row.value(), false),
                    NumberTexts.format(row.share(), true), NumberTexts.format(row.cumulative(), true))));
        }
        final RankingTable table = new RankingTable(ChartTexts.elements(data.metric().getLevel()),
                List.of(MetroBundle.message("charts.column.value"),
                        MetroBundle.message("charts.column.share"),
                        MetroBundle.message("charts.column.cumulative")), rows, navigator);
        final JPanel content = new JPanel(new BorderLayout());
        content.add(ScrollPaneFactory.createScrollPane(table), BorderLayout.CENTER);
        if (data.hasThresholds()) {
            // the colors of the bars; without thresholds there is only one
            content.add(new ZoneLegend(), BorderLayout.SOUTH);
        }
        return ChartTab.withSummary(summary(), content);
    }

    @Override
    public boolean tellsCount() {
        return !concentration.rows().isEmpty();
    }

    @NotNull List<String> summary() {
        final int valued = concentration.valuedCount();
        if (concentration.rows().isEmpty() || valued == 0) {
            return List.of();
        }
        final int half = concentration.elementsFor(0.5);
        final int most = concentration.elementsFor(0.8);
        final List<String> lines = new ArrayList<>(2);
        lines.add(MetroBundle.message("charts.concentration.summary", NumberTexts.formatCount(half),
                NumberTexts.formatCount(valued), NumberTexts.format((double) half / valued, true),
                NumberTexts.formatCount(most), NumberTexts.format((double) most / valued, true), half, most));
        if (concentration.zeroCount() > 0) {
            lines.add(MetroBundle.message("charts.concentration.zeros",
                    NumberTexts.formatCount(concentration.zeroCount())));
        }
        return lines;
    }
}
