package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.catalog.Direction;
import stau.metro.core.Metric;
import stau.metro.core.MetricAbbreviationComparator;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.NumberTexts;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsResult;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.ThresholdResolver;

import java.io.PrintWriter;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/// The tables of an HTML report, one for each level: a row for each element, a column for each metric and, last, the
/// Total and the Average. They are most of the file, with thousands of rows, so a cell has the least markup that says
/// its value: only one beyond a threshold has a class, a marker and a title.
@NonNls
final class HtmlTables {

    private final HtmlReport report;

    HtmlTables(final @NotNull HtmlReport report) {
        this.report = report;
    }

    void write(final @NotNull PrintWriter out) {
        Exporter.line(out, "<p class=\"legend\">" + HtmlReport.text("html.legend") + " "
                + HtmlReport.mark(Severity.WARNING) + HtmlReport.text("summary.severity.warning") + ", "
                + HtmlReport.mark(Severity.ERROR) + HtmlReport.text("summary.severity.error") + "</p>");
        for (MetricLevel level : report.levels()) {
            table(out, level);
        }
    }

    private void table(final PrintWriter out, final MetricLevel level) {
        final MetricsResult results = report.run.getResults(level);
        final Metric[] metrics = results.getMetrics().clone();
        Arrays.sort(metrics, new MetricAbbreviationComparator().thenComparing(Metric::getId));
        final List<List<Limit>> limits = Arrays.stream(metrics).map(this::limitsOf).toList();
        final List<String> keys = report.keysOf(level);
        final String id = HtmlReport.anchor(level);
        Exporter.line(out, "<section class=\"level\" aria-labelledby=\"" + id + "\">");
        // a level closes without the script too
        Exporter.line(out, "<details open><summary><h2 id=\"" + id + "\">"
                + HtmlExporter.escape(LevelNames.longName(level)) + "</h2> <span class=\"count\">"
                + HtmlExporter.escape(NumberTexts.formatCount(keys.size())) + "</span></summary>");
        Exporter.line(out, "<div class=\"scroll\" role=\"region\" tabindex=\"0\" aria-labelledby=\"" + id + "\">");
        Exporter.line(out, "<table class=\"values\">");
        Exporter.line(out, head(metrics, limits));
        Exporter.line(out, "<tbody>");
        for (String key : keys) {
            Exporter.line(out, row(results, metrics, limits, level, key));
        }
        Exporter.line(out, "</tbody>");
        footer(out, results, metrics);
        Exporter.line(out, "</table>");
        Exporter.line(out, "</div>");
        Exporter.line(out, "</details>");
        Exporter.line(out, "</section>");
    }

    private static String head(final Metric[] metrics, final List<List<Limit>> limits) {
        final StringBuilder head = new StringBuilder("<thead><tr><th scope=\"col\">")
                .append(HtmlReport.text("summary.column.element")).append("</th>");
        for (int i = 0; i < metrics.length; i++) {
            // the style shows the title under the abbreviation; a low value is what to look at first in some metrics
            final boolean lowFirst =
                    ThresholdResolver.direction(metrics[i], limits.get(i)) == Direction.HIGHER_IS_BETTER;
            head.append("<th scope=\"col\" class=\"num\"").append(lowFirst ? " data-first=\"asc\"" : "")
                    .append(" title=\"").append(HtmlExporter.escape(metrics[i].getDisplayName())).append("\">")
                    .append(HtmlExporter.escape(metrics[i].getAbbreviation())).append("</th>");
        }
        return head.append("</tr></thead>").toString();
    }

    private String row(final MetricsResult results, final Metric[] metrics, final List<List<Limit>> limits,
                       final MetricLevel level, final String key) {
        final StringBuilder row = new StringBuilder("<tr");
        if (report.isLinked(level, key)) {
            row.append(" id=\"").append(report.rowAnchor(level, key)).append('"');
        }
        final Severity severity = report.severityOf(level, key);
        if (severity.isProblem()) {
            row.append(" data-severity=\"").append(HtmlReport.cssClass(severity)).append('"');
        }
        row.append("><th scope=\"row\">").append(HtmlExporter.escape(report.nameOf(level, key))).append("</th>");
        for (int i = 0; i < metrics.length; i++) {
            cell(row, key, metrics[i], limits.get(i), results.getValueForMetric(metrics[i], key));
        }
        return row.append("</tr>").toString();
    }

    // The thresholds of the metric in the profile; none for a metric the profile does not have
    private List<Limit> limitsOf(final Metric metric) {
        final MetricInstance instance = report.profile.getMetricInstance(metric);
        return instance == null ? List.of() : ThresholdResolver.effectiveLimits(instance);
    }

    private void cell(final StringBuilder row, final String key, final Metric metric, final List<Limit> limits,
                      final @Nullable Double value) {
        if (value == null) {
            row.append("<td></td>");
            return;
        }
        final Assessment assessment = ThresholdResolver.assess(limits, value);
        row.append("<td");
        if (!isPlain(metric, value)) {
            row.append(" data-value=\"").append(Double.isNaN(value) ? "" : value.toString()).append('"');
        }
        if (assessment.severity().isProblem()) {
            beyond(row, key, metric, value, assessment);
        } else {
            row.append('>');
        }
        row.append(HtmlExporter.escape(MetricValueFormat.format(metric, value))).append("</td>");
    }

    // Whether the text of the value is a number that the script can read: not that of an infinite or a saturated one
    private static boolean isPlain(final Metric metric, final double value) {
        final Double saturation = metric.getSaturation();
        return Double.isFinite(value) && (saturation == null || value < saturation);
    }

    // The class and the title of a cell beyond a threshold, and its marker: a symbol, which screen readers do not read,
    // and the word that they do
    private void beyond(final StringBuilder row, final String key, final Metric metric, final double value,
                        final Assessment assessment) {
        final Severity severity = assessment.severity();
        final Limit crossed = Objects.requireNonNull(assessment.crossed());
        final Crossing crossing = new Crossing(metric, value, crossed, severity, Crossing.excess(value, crossed));
        final Acceptance acceptance = report.acceptances.get(metric, key);
        final boolean accepted = acceptance != null && Acceptances.covers(acceptance, value, crossed);
        final String word = HotSpotTexts.severity(severity);
        row.append(" class=\"").append(HtmlReport.cssClass(severity)).append(accepted ? " accepted" : "")
                .append("\" title=\"").append(HtmlExporter.escape(
                        HotSpotTexts.withAcceptance(HotSpotTexts.crossing(crossing), crossing, acceptance)))
                .append("\">").append(HtmlReport.mark(severity)).append("<span class=\"sr\">")
                .append(accepted ? HtmlReport.text("summary.crossing.accepted", word) : HtmlExporter.escape(word))
                .append(": </span>");
    }

    // The Total and Average rows of the table, when some metric has a value for them
    private static void footer(final PrintWriter out, final MetricsResult results, final Metric[] metrics) {
        final boolean hasTotal = Arrays.stream(metrics).anyMatch(metric -> results.getTotalForMetric(metric) != null);
        final boolean hasAverage = Arrays.stream(metrics)
                .anyMatch(metric -> results.getAverageForMetric(metric) != null);
        if (!hasTotal && !hasAverage) {
            return;
        }
        Exporter.line(out, "<tfoot>");
        if (hasTotal) {
            Exporter.line(out, summaryRow("ui.table.row-total", metrics, results::getTotalForMetric, false));
        }
        if (hasAverage) {
            Exporter.line(out, summaryRow("ui.table.row-mean", metrics, results::getAverageForMetric, true));
        }
        Exporter.line(out, "</tfoot>");
    }

    private static String summaryRow(final String nameKey, final Metric[] metrics,
                                     final Function<Metric, @Nullable Double> value, final boolean average) {
        final StringBuilder row = new StringBuilder("<tr><th scope=\"row\">")
                .append(HtmlReport.text(nameKey)).append("</th>");
        for (Metric metric : metrics) {
            final Double shown = value.apply(metric);
            row.append("<td>").append(shown == null ? ""
                    : HtmlExporter.escape(MetricValueFormat.format(metric, shown, average))).append("</td>");
        }
        return row.append("</tr>").toString();
    }
}
