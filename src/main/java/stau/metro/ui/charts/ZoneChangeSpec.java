package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.thresholds.Severity;
import stau.metro.ui.results.ChartData;

import java.util.List;
import java.util.Map;

import static stau.metro.ui.charts.SpecSupport.*;

/**
 * For each zone, how many elements it had in the snapshot and has now, side by side.
 */
final class ZoneChangeSpec {

    private static final String SNAPSHOT = "SNAPSHOT";
    private static final String NOW = "NOW";
    private static final double SNAPSHOT_ALPHA = 0.4;
    private static final double HEADROOM = 1.15;
    private static final double COUNT_GAP = 0.01;
    // The least height of the bar of a zone that has elements, as a share of the axis: some three pixels
    private static final double LEAST_HEIGHT = 0.02;

    private ZoneChangeSpec() {
    }

    private record Period(String key, String text, ZoneCounts counts) {
    }

    // A new map for each layer: specs do not share instances
    private static Map<String, Object> dodge() {
        return map("name", "dodge", "width", 0.9);
    }

    static @NotNull Map<String, Object> build(@NotNull ChartData data, @NotNull ChangeSummary summary) {
        final String snapshot = MetroBundle.message("charts.series.before");
        final String now = MetroBundle.message("charts.series.now");
        final List<Object> zone = list();
        final List<Object> periodKey = list();
        final List<Object> count = list();
        final List<Object> label = list();
        final List<Object> tip = list();
        final List<Period> periods = List.of(new Period(SNAPSHOT, snapshot, summary.before()),
                new Period(NOW, now, summary.after()));
        int top = 1;
        for (Severity severity : ZoneCounts.ZONES) {
            for (Period period : periods) {
                final int value = period.counts().get(severity);
                zone.add(severity.name());
                periodKey.add(period.key());
                count.add(value);
                label.add(NumberTexts.formatCount(value));
                tip.add(MetroBundle.message("charts.changes.tip", ChartTexts.zone(severity), period.text(),
                        NumberTexts.formatCount(value)));
                top = Math.max(top, value);
            }
        }
        // a few errors beside hundreds of elements that are fine are seen too; the number over the bar is the count
        final double least = top * HEADROOM * LEAST_HEIGHT;
        final List<Object> drawn = list();
        for (Object value : count) {
            final int of = (Integer) value;
            drawn.add(of == 0 ? 0.0 : Math.max(of, least));
        }
        final List<Object> layers = list(
                map("geom", "bar", "stat", "identity", "position", dodge(), "size", 0.0,
                        "mapping", map("x", "zone", "y", "drawn", "fill", "zone", "alpha", "period",
                                "group", "period"),
                        "tooltips", tipTooltips()),
                map("geom", "text", "position", dodge(),
                        "mapping", map("x", "zone", "y", "drawn", "label", "label", "group", "period"),
                        "vjust", "bottom", "nudge_y", top * COUNT_GAP, "size", COUNT_TEXT_SIZE,
                        "color", ChartTheme.foreground(), "family", ChartTheme.fontFamily(), "tooltips", "none"));
        final List<Object> zoneNames = list();
        final List<Object> zoneLabels = list();
        final List<Object> zoneColors = list();
        for (Severity severity : ZoneCounts.ZONES) {
            zoneNames.add(severity.name());
            zoneLabels.add(ChartTexts.zone(severity));
            zoneColors.add(ChartTheme.zoneHex(severity));
        }
        final Map<String, Object> spec = plot(layers, list(
                map("aesthetic", "x", "name", MetroBundle.message("charts.column.zone"),
                        "limits", zoneNames, "labels", zoneLabels),
                countScale(ChartTexts.elements(data.metric().getLevel()), top * HEADROOM),
                map("aesthetic", "fill", "values", zoneColors, "limits", copy(zoneNames), "guide", "none"),
                map("aesthetic", "alpha", "name", "", "values", list(SNAPSHOT_ALPHA, 1.0),
                        "limits", list(SNAPSHOT, NOW), "labels", list(snapshot, now))));
        spec.put("data", map("zone", zone, "period", periodKey, "count", count, "drawn", drawn,
                "label", label, "tip", tip));
        spec.put("guides", map("alpha", map("name", "legend", "override_aes",
                map("fill", ChartTheme.zoneHex(Severity.OK), "color", ChartTheme.background()))));
        return spec;
    }
}
