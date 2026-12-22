package stau.metro.ui.charts;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.help.ThresholdTexts;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.ThresholdResolver;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartElement;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/// The texts of the map: tooltip, legend, summary and what a screen reader says of it.
final class MapTexts {

    record LegendEntry(@NotNull MapFill fill, @NotNull @Nls String text) {
    }

    private MapTexts() {
    }

    /// @return the whole name, the value, its assessment when the metric has thresholds, and the lines
    static @NotNull List<String> tooltipLines(@NotNull ChartData data, @NotNull MapItem item) {
        final Metric metric = data.metric();
        final ChartElement element = item.element();
        final Double value = element.current();
        final List<String> lines = new ArrayList<>(4);
        lines.add(element.shownName());
        if (value == null) {
            lines.add(MetroBundle.message("charts.map.tip.no.value", metric.getAbbreviation()));
        } else {
            lines.add(MetroBundle.message("charts.map.tip.value", metric.getAbbreviation(),
                    MetricValueFormat.format(metric, value)));
            final String assessment = ThresholdTexts.cellTooltip(metric, value,
                    ThresholdResolver.assess(data.limits(), value));
            if (assessment != null) {
                lines.add(assessment);
            }
        }
        lines.add(MetroBundle.message("charts.map.tip.lines", NumberTexts.formatCount(item.lines())));
        return List.copyOf(lines);
    }

    /// @return the lines of the tooltip as HTML, each one escaped
    static @NotNull @Nls String tooltip(@NotNull ChartData data, @NotNull MapItem item) {
        return tooltipLines(data, item).stream().map(StringUtil::escapeXmlEntities)
                .collect(Collectors.joining("<br>", "<html>", "</html>"));
    }

    /// @return the zones, or the five tones with a text on the first and the last; "No value" last when it is used
    static @NotNull List<LegendEntry> legend(boolean thresholds, @NotNull Set<MapFill> used) {
        final List<LegendEntry> entries = new ArrayList<>(6);
        if (thresholds) {
            entries.add(new LegendEntry(MapFill.INSIDE, ChartTexts.zone(Severity.OK)));
            entries.add(new LegendEntry(MapFill.WARNING, ChartTexts.zone(Severity.WARNING)));
            entries.add(new LegendEntry(MapFill.ERROR, ChartTexts.zone(Severity.ERROR)));
        } else {
            entries.add(new LegendEntry(MapFill.Q1, MetroBundle.message("charts.map.legend.low")));
            entries.add(new LegendEntry(MapFill.Q2, ""));
            entries.add(new LegendEntry(MapFill.Q3, ""));
            entries.add(new LegendEntry(MapFill.Q4, ""));
            entries.add(new LegendEntry(MapFill.Q5, MetroBundle.message("charts.map.legend.high")));
        }
        if (used.contains(MapFill.NO_VALUE)) {
            entries.add(new LegendEntry(MapFill.NO_VALUE, MetroBundle.message("charts.map.legend.no.value")));
        }
        return List.copyOf(entries);
    }

    /// @return the elements and lines of the map, the elements left out if there are any, and how to use it
    static @NotNull List<String> summary(@NotNull ChartData data, @NotNull MapGroup root, int missing) {
        final List<String> lines = new ArrayList<>(3);
        lines.add(MetroBundle.message("charts.map.summary", ChartTexts.elements(data.metric().getLevel()),
                NumberTexts.formatCount(root.allItems().size()), NumberTexts.formatCount(root.lines())));
        if (missing > 0) {
            lines.add(MetroBundle.message("charts.map.missing", NumberTexts.formatCount(missing)));
        }
        lines.add(MetroBundle.message("charts.map.hint"));
        lines.add(MetroBundle.message("charts.map.hint.keys"));
        return List.copyOf(lines);
    }

    static @NotNull @Nls String accessibleName(@NotNull ChartData data) {
        return MetroBundle.message("charts.map.accessible.name", data.metric().getDisplayName());
    }

    static @NotNull @Nls String accessibleDescription(@NotNull ChartData data, @NotNull MapGroup root) {
        final List<MapItem> items = root.allItems();
        final String count = NumberTexts.formatCount(items.size());
        if (!data.hasThresholds()) {
            return MetroBundle.message("charts.map.accessible.plain", count, items.size());
        }
        final long errors = items.stream().filter(item -> item.fill() == MapFill.ERROR).count();
        final long warnings = items.stream().filter(item -> item.fill() == MapFill.WARNING).count();
        return MetroBundle.message("charts.map.accessible.zones", count, NumberTexts.formatCount(errors),
                NumberTexts.formatCount(warnings), items.size());
    }

    /// @return what a screen reader says when the keyboard is on a rectangle: an element as its tooltip does, a group
    /// by its name, its elements and lines, and what Enter does
    static @NotNull @Nls String focusDescription(@NotNull ChartData data, @NotNull MapNode node) {
        if (node instanceof MapItem item) {
            return String.join(". ", tooltipLines(data, item));
        }
        final MapGroup group = (MapGroup) node;
        return MetroBundle.message("charts.map.accessible.group", groupTitle(group),
                NumberTexts.formatCount(group.allItems().size()), NumberTexts.formatCount(group.lines()),
                group.allItems().size(), group.lines());
    }

    /// @return where the map is zoomed in: the whole map, then each group down to the one shown
    static @NotNull @Nls String breadcrumb(@NotNull List<MapGroup> path) {
        final List<String> names = new ArrayList<>(path.size());
        names.add(MetroBundle.message("charts.map.root"));
        for (MapGroup group : path.subList(1, path.size())) {
            names.add(groupTitle(group));
        }
        return String.join(" › ", names);
    }

    /// @return the name of the group, with its qualifier if it has one; a text for the default package
    static @NotNull @Nls String groupTitle(@NotNull MapGroup group) {
        final String name = group.name().isEmpty() ? MetroBundle.message("charts.map.default.package") : group.name();
        return group.qualifier().isEmpty() ? name : name + " (" + group.qualifier() + ")";
    }
}
