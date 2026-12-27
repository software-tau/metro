package stau.metro.ui.charts;

import com.intellij.openapi.Disposable;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.thresholds.Severity;
import stau.metro.ui.ImageExport;
import stau.metro.ui.results.ChartData;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * What changed since the snapshot?
 */
final class ChangesTab implements ChartTab {

    private final ChartData data;
    private final ChangeSummary summary;
    private final Predicate<String> navigator;

    ChangesTab(@NotNull ChartData data, @NotNull Predicate<String> navigator) {
        this.data = data;
        this.navigator = navigator;
        summary = ChangeSummary.of(data.elements(), data.direction());
    }

    @Override
    public @NotNull ChartKind kind() {
        return ChartKind.CHANGES;
    }

    @Override
    public @NotNull JComponent build(@NotNull Disposable parent) {
        if (summary.noneCompared()) {
            return ChartTab.withSummary(summary(),
                    ChartTab.message(MetroBundle.message("charts.changes.none.compared")));
        }
        final JComponent ranking = ranking();
        if (!data.hasThresholds()) {
            return ChartTab.withSummary(summary(), ranking);
        }
        final OnePixelSplitter splitter = new OnePixelSplitter(true, 0.45f);
        splitter.setFirstComponent(
                ChartTab.chart(kind(), data.metric(), ZoneChangeSpec.build(data, summary), parent));
        splitter.setSecondComponent(ranking);
        return ChartTab.withSummary(summary(), splitter);
    }

    @Override
    public boolean exportable() {
        return data.hasThresholds() && !summary.noneCompared();
    }

    /**
     * @return the zones before and now, when the metric has thresholds and there are elements compared; the table of
     * the ranking is not an image
     */
    @Override
    public @Nullable ImageExport export() {
        return exportable() ? new PlotExport(ZoneChangeSpec.build(data, summary)) : null;
    }

    @NotNull List<String> summary() {
        final List<String> lines = new ArrayList<>(4);
        lines.add(MetroBundle.message("charts.changes.summary",
                ChartTexts.elements(data.metric().getLevel()), NumberTexts.formatCount(summary.total()),
                NumberTexts.formatCount(summary.added()), NumberTexts.formatCount(summary.removed())));
        if (!summary.noneCompared()) {
            addChanges(lines);
        }
        if (summary.notCompared() > 0) {
            lines.add(MetroBundle.message("charts.changes.not.compared",
                    NumberTexts.formatCount(summary.notCompared())));
        }
        return lines;
    }

    // The zones before and now, or the statistics of a metric without thresholds
    private void addChanges(List<String> lines) {
        if (data.hasThresholds()) {
            final List<String> zones = new ArrayList<>(ZoneCounts.ZONES.size());
            for (Severity zone : ZoneCounts.ZONES) {
                final int before = summary.before().get(zone);
                final int after = summary.after().get(zone);
                zones.add(before == after
                        ? MetroBundle.message("charts.changes.zone", ChartTexts.zone(zone),
                        NumberTexts.formatCount(before), NumberTexts.formatCount(after))
                        : MetroBundle.message("charts.changes.zone.delta", ChartTexts.zone(zone),
                        NumberTexts.formatCount(before), NumberTexts.formatCount(after),
                        NumberTexts.formatDelta(after - before, false)));
            }
            lines.add(String.join(" · ", zones));
            final ZoneCounts added = summary.addedZones();
            if (added.warning() + added.error() > 0) {
                lines.add(MetroBundle.message("charts.changes.added.zones",
                        NumberTexts.formatCount(added.error()), NumberTexts.formatCount(added.warning())));
            }
        } else if (summary.statsBefore() != null && summary.statsAfter() != null) {
            final Metric metric = data.metric();
            final ChangeSummary.Stats before = summary.statsBefore();
            final ChangeSummary.Stats after = summary.statsAfter();
            lines.add(MetroBundle.message("charts.changes.stats",
                    ChartTexts.value(metric, before.mean()), ChartTexts.value(metric, after.mean()),
                    ChartTexts.value(metric, before.median()), ChartTexts.value(metric, after.median()),
                    ChartTexts.value(metric, before.max()), ChartTexts.value(metric, after.max())));
        }
    }

    private JComponent ranking() {
        final JBLabel title = new JBLabel(MetroBundle.message(summary.neutral()
                ? "charts.changes.changed" : "charts.changes.worse"));
        title.setBorder(JBUI.Borders.empty(4, 0));
        final JPanel panel = new JPanel(new BorderLayout());
        panel.add(title, BorderLayout.NORTH);
        if (summary.ranking().isEmpty()) {
            panel.add(ChartTab.message(MetroBundle.message(summary.neutral()
                    ? "charts.changes.none.changed" : "charts.changes.none.worse")), BorderLayout.CENTER);
            return panel;
        }
        final Metric metric = data.metric();
        final List<RankingRow> rows = new ArrayList<>(summary.ranking().size());
        final Map<String, String> shown = data.shownNames();
        for (ChangeSummary.Row row : summary.ranking()) {
            final boolean zoneChanged = row.zoneBefore() != row.zoneAfter()
                    && row.zoneBefore() != Severity.NONE && row.zoneAfter() != Severity.NONE;
            rows.add(new RankingRow(row.name(), shown.getOrDefault(row.name(), row.name()), row.delta(),
                    row.zoneAfter(), List.of(
                    ChartTexts.value(metric, row.before()), ChartTexts.value(metric, row.after()),
                    ChartTexts.isSaturated(metric, row.before()) || ChartTexts.isSaturated(metric, row.after())
                            ? "" : NumberTexts.formatDelta(row.delta(), data.isRatio()),
                    zoneChanged ? ChartTexts.zoneChange(row.zoneBefore(), row.zoneAfter()) : "")));
        }
        final RankingTable table = new RankingTable(ChartTexts.elements(data.metric().getLevel()),
                List.of(MetroBundle.message("charts.column.before"),
                        MetroBundle.message("charts.column.after"),
                        MetroBundle.message("charts.column.delta"),
                        MetroBundle.message("charts.column.zone")), rows, navigator);
        panel.add(ScrollPaneFactory.createScrollPane(table), BorderLayout.CENTER);
        return panel;
    }
}
