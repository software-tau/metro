package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.core.Metric;
import stau.metro.core.MetricAbbreviationComparator;
import stau.metro.core.MetricLevel;
import stau.metro.help.ThresholdTexts;
import stau.metro.hotspots.Crossing;
import stau.metro.i18n.LevelNames;
import stau.metro.profile.MetricInstance;

import java.io.PrintWriter;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/// What each metric of an HTML report measures, with its thresholds in the profile: who reads it does not have the help
/// of the plugin at hand. It is closed until somebody asks for it.
@NonNls
final class HtmlMetrics {

    static final String ANCHOR = "metrics";

    private HtmlMetrics() {
    }

    static void write(final @NotNull PrintWriter out, final @NotNull HtmlReport report) {
        final Collection<Metric> metrics = report.content.hasTables() ? report.run.getMetrics()
                : report.hotSpots.hotSpots().stream().flatMap(hotSpot -> hotSpot.crossings().stream())
                .map(Crossing::metric).distinct().toList();
        // a metric of several categories has one row for all of them, unless its thresholds are others
        final Map<Row, Set<MetricLevel>> rows = new LinkedHashMap<>();
        metrics.stream().sorted(new MetricAbbreviationComparator().thenComparing(Metric::getId))
                .forEach(metric -> rows.computeIfAbsent(rowOf(metric, report.profile.getMetricInstance(metric)),
                        row -> EnumSet.noneOf(MetricLevel.class)).add(metric.getLevel()));
        Exporter.line(out, "<section aria-labelledby=\"" + ANCHOR + "\">");
        Exporter.line(out, "<details><summary><h2 id=\"" + ANCHOR + "\">" + HtmlReport.text("html.metrics")
                + "</h2></summary>");
        Exporter.line(out, "<div class=\"scroll\" role=\"region\" tabindex=\"0\" aria-labelledby=\"" + ANCHOR + "\">");
        Exporter.line(out, "<table class=\"metrics\">");
        final StringBuilder head = new StringBuilder("<thead><tr>");
        for (String key : List.of("html.metrics.abbreviation", "html.metrics.name", "summary.column.category",
                "html.metrics.meaning", "html.metrics.thresholds")) {
            head.append("<th scope=\"col\">").append(HtmlReport.text(key)).append("</th>");
        }
        Exporter.line(out, head.append("</tr></thead>"));
        Exporter.line(out, "<tbody>");
        rows.forEach((row, levels) -> Exporter.line(out, "<tr><th scope=\"row\">"
                + HtmlExporter.escape(row.abbreviation()) + "</th><td>" + HtmlExporter.escape(row.name()) + "</td><td>"
                + HtmlExporter.escape(levels.stream().map(LevelNames::shortName).collect(Collectors.joining(", ")))
                + "</td><td>" + row.meaning() + "</td><td>" + HtmlExporter.escape(row.thresholds()) + "</td></tr>"));
        Exporter.line(out, "</tbody>");
        Exporter.line(out, "</table>");
        Exporter.line(out, "</div>");
        Exporter.line(out, "</details>");
        Exporter.line(out, "</section>");
    }

    // The summary is markup of the help of the plugin, one sentence with <code> at most
    private static Row rowOf(final Metric metric, final @Nullable MetricInstance instance) {
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric);
        return new Row(metric.getAbbreviation(), metric.getDisplayName(),
                concept == null ? "" : Objects.requireNonNullElse(concept.summary(), ""),
                instance == null ? "" : ThresholdTexts.limitsSummary(instance));
    }

    private record Row(@NotNull String abbreviation, @NotNull String name, @NotNull String meaning,
                       @NotNull String thresholds) {
    }
}
