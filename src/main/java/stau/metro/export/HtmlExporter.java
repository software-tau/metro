package stau.metro.export;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.MetricAbbreviationComparator;
import stau.metro.core.MetricLevel;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.frequency.FrequencyTexts;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.DesignSmell;
import stau.metro.hotspots.HotSpot;
import stau.metro.baseline.Acceptances;
import stau.metro.hotspots.HotSpotFinder;
import stau.metro.hotspots.HotSpotGroup;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.hotspots.SmellTexts;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.ElementNames;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.PluginVersion;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.ThresholdResolver;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/// Writes a run as one self-contained HTML file: a header (project, scope, profile, date and plugin version), the
/// Summary with the hot spots, and a table per level with a cell coloured by the thresholds of the profile.
///
/// The file loads nothing: the style is inside it, there is no script, and a Content-Security-Policy turns off every
/// request to the network. It follows the light or dark mode of the system. Colour is never the only sign of a
/// level: a cell beyond a threshold also has a marker and, for a screen reader, the word Warning or Error. The text is
/// in the language of the plugin, with the values formatted as in the results tables; every text that is not markup
/// (names of elements, project, profile, scope, metrics) is escaped.
///
/// The Summary leaves out the values that an acceptance of the project covers, as the Summary tab does by default, and
/// says how many elements it leaves out for that.
///
/// A report of only the rows shown has the tables and not the Summary, and one of only the Summary has no tables; the
/// header then says which it is.
@NonNls
public class HtmlExporter implements Exporter {

    private static final String MARK_WARNING = "▲";
    private static final String MARK_ERROR = "✖";
    private static final String NO_VALUE_MARK = "–";

    private static final String STYLE = """
            :root { color-scheme: light dark; --bg: #ffffff; --fg: #1b1f23; --muted: #57606a; --line: #d0d7de;
              --head: #f3f5f7; --warn-bg: #fff1b8; --warn-fg: #5c4000; --err-bg: #ffd6d2; --err-fg: #7a0a1c;
              --link: #0550ae; }
            @media (prefers-color-scheme: dark) {
              :root { --bg: #0d1117; --fg: #e6edf3; --muted: #9da7b3; --line: #30363d; --head: #161b22;
                --warn-bg: #4d3d00; --warn-fg: #ffe08a; --err-bg: #5e1b1b; --err-fg: #ffbab4; --link: #79b8ff; } }
            * { box-sizing: border-box; }
            body { margin: 0; padding: 1.5rem; background: var(--bg); color: var(--fg);
              font: 14px/1.45 system-ui, -apple-system, "Segoe UI", Roboto, sans-serif; }
            h1 { margin: 0 0 .75rem; font-size: 1.6rem; }
            h2 { margin: 2rem 0 .5rem; font-size: 1.2rem; }
            a { color: var(--link); }
            dl.meta { display: grid; grid-template-columns: max-content 1fr; gap: .15rem 1rem; margin: 0 0 1rem; }
            dl.meta dt { color: var(--muted); }
            dl.meta dd { margin: 0; overflow-wrap: anywhere; }
            nav ul { display: flex; flex-wrap: wrap; gap: .25rem 1.25rem; margin: 0 0 1rem; padding: 0;
              list-style: none; }
            .legend { color: var(--muted); margin: 0 0 1rem; }
            .scroll { overflow-x: auto; max-width: 100%; }
            table { border-collapse: collapse; }
            caption { text-align: left; }
            th, td { border: 1px solid var(--line); padding: .25rem .6rem; vertical-align: top; }
            thead th { background: var(--head); text-align: left; }
            tbody th { font-weight: normal; text-align: left; overflow-wrap: anywhere; }
            tfoot th, tfoot td { background: var(--head); font-weight: 600; }
            td.num { text-align: right; font-variant-numeric: tabular-nums; white-space: nowrap; }
            thead th.num { text-align: right; }
            td.warning, td.error { font-weight: 600; }
            td.warning { background: var(--warn-bg); color: var(--warn-fg); }
            td.error { background: var(--err-bg); color: var(--err-fg); }
            td.empty { color: var(--muted); }
            th.child { padding-left: 1.75rem; }
            .mark { margin-right: .3em; }
            .sr { position: absolute; width: 1px; height: 1px; margin: -1px; padding: 0; overflow: hidden;
              clip: rect(0 0 0 0); white-space: nowrap; border: 0; }
            @media print { body { padding: 0; } .scroll { overflow: visible; } }
            """;

    private final MetricsRun run;
    private final MetricsProfile profile;
    private final ExportContent content;
    private final Acceptances acceptances;
    private final ChangeFrequency frequency;
    private PrintWriter out;

    /// A report of everything.
    ///
    /// @param profile the profile the run was calculated with: its thresholds colour the cells and pick the hot spots
    public HtmlExporter(final @NotNull MetricsRun run, final @NotNull MetricsProfile profile) {
        this(run, profile, ExportContent.ALL);
    }

    /// @param run     for [ExportContent#SHOWN_ROWS], the run without the rows the tables hide
    /// @param profile the profile the run was calculated with: its thresholds colour the cells and pick the hot spots
    public HtmlExporter(final @NotNull MetricsRun run, final @NotNull MetricsProfile profile,
                        final @NotNull ExportContent content) {
        this(run, profile, content, Acceptances.NONE);
    }

    /// @param run         for [ExportContent#SHOWN_ROWS], the run without the rows the tables hide
    /// @param profile     the profile the run was calculated with: its thresholds colour the cells and pick the hot
    ///                    spots
    /// @param acceptances the acceptances of the project, whose values the Summary leaves out
    public HtmlExporter(final @NotNull MetricsRun run, final @NotNull MetricsProfile profile,
                        final @NotNull ExportContent content, final @NotNull Acceptances acceptances) {
        this(run, profile, content, acceptances, ChangeFrequency.NONE);
    }

    /// As above, with how often the hot spots change.
    ///
    /// @param frequency the commits that changed the files of the hot spots, written only when some were counted
    public HtmlExporter(final @NotNull MetricsRun run, final @NotNull MetricsProfile profile,
                        final @NotNull ExportContent content, final @NotNull Acceptances acceptances,
                        final @NotNull ChangeFrequency frequency) {
        this.run = run;
        this.profile = profile;
        this.content = content;
        this.acceptances = acceptances;
        this.frequency = frequency;
    }

    /// Escapes a text for HTML, in content or in a quoted attribute: `&`, `<`, `>`, `"` and `'` become entities, and a
    /// control character that HTML does not allow becomes the replacement character.
    static @NotNull String escape(final @Nullable String text) {
        if (text == null) {
            return "";
        }
        final StringBuilder escaped = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            switch (c) {
                case '&' -> escaped.append("&amp;");
                case '<' -> escaped.append("&lt;");
                case '>' -> escaped.append("&gt;");
                case '"' -> escaped.append("&quot;");
                case '\'' -> escaped.append("&#39;");
                default -> escaped.append(c < ' ' && c != '\n' && c != '\t' && c != '\r' || c == '\u007F'
                        ? '�' : c);
            }
        }
        return escaped.toString();
    }

    @Override
    public void export(final PrintWriter writer) throws IOException {
        // The whole text first: a missing profile name or time stamp fails before anything is written
        final String profileName = Objects.requireNonNull(run.getProfileName());
        final String timestamp = Objects.requireNonNull(run.getTimestamp()).toDisplayString();
        out = writer;
        try {
            final String language = StauLocale.current().getLanguage();
            final String title = MetroBundle.message("html.title");
            line("<!DOCTYPE html>");
            line("<html lang=\"" + escape(language) + "\">");
            line("<head>");
            line("<meta charset=\"utf-8\">");
            line("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'\">");
            line("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">");
            line("<meta name=\"color-scheme\" content=\"light dark\">");
            final String projectName = run.getProjectName();
            line("<title>" + escape(projectName == null ? title : title + " - " + projectName) + "</title>");
            line("<style>");
            writer.print(STYLE);
            line("</style>");
            line("</head>");
            line("<body>");
            header(title, projectName, profileName, timestamp);
            final List<MetricLevel> levels = Arrays.stream(MetricLevel.values())
                    .filter(level -> content.hasTables() && run.getResults(level).getMetrics().length > 0).toList();
            navigation(levels);
            if (content != ExportContent.SHOWN_ROWS) {
                summary();
            }
            for (MetricLevel level : levels) {
                levelTable(level);
            }
            line("</body>");
            line("</html>");
            writer.flush();
            Exporter.checkWritten(writer);
        } finally {
            out = null;
        }
    }

    private void line(final String text) {
        out.print(text);
        out.print('\n');
    }

    private void header(final String title, final @Nullable String projectName, final String profileName,
                        final String timestamp) {
        line("<header>");
        line("<h1>" + escape(title) + "</h1>");
        line("<dl class=\"meta\">");
        if (projectName != null) {
            meta("html.header.project", projectName);
        }
        final String scopeName = run.getScopeName();
        if (scopeName != null) {
            meta("html.header.scope", scopeName);
        }
        meta("html.header.profile", profileName);
        meta("html.header.date", timestamp);
        meta("html.header.version", PluginVersion.get());
        if (content != ExportContent.ALL) {
            meta("html.header.content", MetroBundle.message(content == ExportContent.SUMMARY
                    ? "html.content.summary" : "html.content.shown-rows"));
        }
        line("</dl>");
        line("<p class=\"legend\">" + escape(MetroBundle.message("html.legend")) + " <span class=\"mark\" "
                + "aria-hidden=\"true\">" + MARK_WARNING + "</span>" + escape(MetroBundle.message("summary.severity.warning"))
                + ", <span class=\"mark\" aria-hidden=\"true\">" + MARK_ERROR + "</span>"
                + escape(MetroBundle.message("summary.severity.error")) + "</p>");
        line("</header>");
    }

    private void meta(final String key, final String value) {
        line("<dt>" + escape(MetroBundle.message(key)) + "</dt><dd>" + escape(value) + "</dd>");
    }

    private void navigation(final List<MetricLevel> levels) {
        line("<nav aria-label=\"" + escape(MetroBundle.message("html.nav")) + "\">");
        line("<ul>");
        if (content != ExportContent.SHOWN_ROWS) {
            line("<li><a href=\"#summary\">" + escape(MetroBundle.message("summary.tab")) + "</a></li>");
        }
        for (MetricLevel level : levels) {
            line("<li><a href=\"#" + anchor(level) + "\">" + escape(LevelNames.longName(level)) + "</a></li>");
        }
        line("</ul>");
        line("</nav>");
        line("<main>");
    }

    private static String anchor(final MetricLevel level) {
        return "level-" + level.exportName().toLowerCase(Locale.ROOT);
    }

    // The Summary: the hot spots as the tab shows them, the methods under their class, or what it says when it has none
    private void summary() {
        final HotSpotReport report = HotSpotFinder.find(run, null, profile, acceptances, false);
        line("<section aria-labelledby=\"summary\">");
        line("<h2 id=\"summary\">" + escape(MetroBundle.message("summary.tab")) + "</h2>");
        if (!report.hasThresholds() || report.hotSpots().isEmpty()) {
            line("<p>" + escape(HotSpotTexts.emptySummary(report)) + "</p>");
            line("</section>");
            return;
        }
        line("<p>" + escape(HotSpotTexts.globalLine(report)) + "</p>");
        if (!frequency.isEmpty()) {
            // what the tooltips of the Summary tab say
            line("<p>" + escape(FrequencyTexts.commitsMeaning(frequency)) + " "
                    + escape(MetroBundle.message("summary.priority.meaning")) + "</p>");
        }
        final Set<DesignSmell> smells = SmellTexts.count(report.hotSpots()).keySet();
        if (!smells.isEmpty()) {
            // the rules of the smells found; the values of each element are in the title of its cell
            line("<ul>");
            smells.forEach(smell -> line("<li>" + escape(SmellTexts.rule(smell)) + "</li>"));
            line("</ul>");
        }
        line("<div class=\"scroll\" role=\"region\" tabindex=\"0\" aria-labelledby=\"summary\">");
        line("<table>");
        line("<thead><tr><th scope=\"col\">" + escape(MetroBundle.message("html.column.severity")) + "</th>"
                + header("summary.column.element") + header("summary.column.category")
                + (smells.isEmpty() ? "" : header("summary.column.smells"))
                + numberHeader("summary.column.excess")
                + (frequency.isEmpty() ? "" : numberHeader("summary.column.commits")
                + numberHeader("summary.column.priority"))
                + numberHeader("summary.column.count")
                + header("summary.column.explanation") + "</tr></thead>");
        line("<tbody>");
        for (HotSpotGroup group : HotSpotGroups.group(report.hotSpots(), HotSpotGroups.typesOf(run))) {
            final HotSpot hotSpot = group.hotSpot();
            hotSpotRow(group.level(), elementText(group.level(), group.element()), hotSpot,
                    smells.isEmpty() ? null : smellsCell(SmellTexts.names(group), SmellTexts.explanations(group)),
                    HotSpotTexts.explanation(group), false);
            for (HotSpot method : group.methods()) {
                hotSpotRow(method.level(), HotSpotGroups.nameIn(method.element(), group.element()), method,
                        smells.isEmpty() ? null : smellsCell(SmellTexts.names(method.smells()),
                                SmellTexts.explanations(method.smells())),
                        HotSpotTexts.explanation(method), true);
            }
        }
        line("</tbody>");
        line("</table>");
        line("</div>");
        line("</section>");
    }

    private static String header(final String key) {
        return "<th scope=\"col\">" + escape(MetroBundle.message(key)) + "</th>";
    }

    private static String numberHeader(final String key) {
        return "<th scope=\"col\" class=\"num\">" + escape(MetroBundle.message(key)) + "</th>";
    }

    // The names of the smells, with the values that show each one in the title, a line for each
    private static String smellsCell(final String names, final List<String> explanations) {
        return (explanations.isEmpty() ? "<td>"
                : "<td title=\"" + escape(String.join("\n", explanations)) + "\">") + escape(names) + "</td>";
    }

    // A class listed only for its methods has no hot spot of its own: no severity, excess, commits or count. The cell
    // of the smells is null when the table has no column for them
    private void hotSpotRow(final MetricLevel level, final String element, final @Nullable HotSpot hotSpot,
                            final @Nullable String smellsCell, final String explanation, final boolean child) {
        final StringBuilder row = new StringBuilder("<tr>");
        if (hotSpot == null) {
            row.append("<td></td>");
        } else {
            row.append("<td class=\"").append(cssClass(hotSpot.severity())).append("\">")
                    .append(marker(hotSpot.severity(), true)).append("</td>");
        }
        row.append("<th scope=\"row\"").append(child ? " class=\"child\"" : "").append(">")
                .append(escape(element)).append("</th>");
        row.append("<td>").append(escape(HotSpotTexts.level(level))).append("</td>");
        if (smellsCell != null) {
            row.append(smellsCell);
        }
        row.append("<td class=\"num\">")
                .append(hotSpot == null ? "" : escape(HotSpotTexts.excess(hotSpot.mostExceeded()))).append("</td>");
        if (!frequency.isEmpty()) {
            row.append("<td class=\"num\">")
                    .append(hotSpot == null ? "" : escape(FrequencyTexts.commits(frequency.commitsOf(hotSpot))))
                    .append("</td><td class=\"num\">")
                    .append(hotSpot == null ? "" : escape(FrequencyTexts.priority(frequency.priorityOf(hotSpot))))
                    .append("</td>");
        }
        row.append("<td class=\"num\">")
                .append(hotSpot == null ? "" : escape(String.valueOf(hotSpot.count()))).append("</td>");
        row.append("<td>").append(escape(explanation)).append("</td></tr>");
        line(row.toString());
    }

    private String elementText(final MetricLevel level, final String key) {
        return ElementNames.of(level, run.getResults(level), null, key);
    }

    private static String cssClass(final Severity severity) {
        return switch (severity) {
            case WARNING -> "warning";
            case ERROR -> "error";
            case NONE, OK -> "";
        };
    }

    // The marker of a cell beyond a threshold: a symbol, hidden from screen readers, and the word that they read; with
    // `visibleWord` the word is also shown (the Summary has a column for it)
    private static String marker(final Severity severity, final boolean visibleWord) {
        final boolean error = severity == Severity.ERROR;
        final String word = escape(MetroBundle.message(error ? "summary.severity.error" : "summary.severity.warning"));
        return "<span class=\"mark\" aria-hidden=\"true\">" + (error ? MARK_ERROR : MARK_WARNING) + "</span>"
                + (visibleWord ? word : "<span class=\"sr\">" + word + ": </span>");
    }

    private void levelTable(final MetricLevel level) {
        final MetricsResult results = run.getResults(level);
        final Metric[] metrics = results.getMetrics().clone();
        Arrays.sort(metrics, new MetricAbbreviationComparator().thenComparing(Metric::getId));
        final List<List<Limit>> limits = Arrays.stream(metrics).map(this::limitsOf).toList();
        final String id = anchor(level);
        final StringBuilder head = new StringBuilder("<thead><tr><th scope=\"col\">")
                .append(escape(MetroBundle.message("summary.column.element"))).append("</th>");
        for (Metric metric : metrics) {
            head.append("<th scope=\"col\" class=\"num\" title=\"").append(escape(metric.getDisplayName()))
                    .append("\">").append(escape(metric.getAbbreviation())).append("</th>");
        }
        head.append("</tr></thead>");

        line("<section aria-labelledby=\"" + id + "\">");
        line("<h2 id=\"" + id + "\">" + escape(LevelNames.longName(level)) + "</h2>");
        line("<div class=\"scroll\" role=\"region\" tabindex=\"0\" aria-labelledby=\"" + id + "\">");
        line("<table>");
        line(head.toString());
        line("<tbody>");
        final Map<String, String> names = new HashMap<>();
        for (String key : results.getMeasuredObjects()) {
            names.put(key, elementText(level, key));
        }
        final List<String> keys = Arrays.stream(results.getMeasuredObjects())
                .sorted(Comparator.comparing(names::get, StringUtil::naturalCompare)).toList();
        for (String key : keys) {
            final StringBuilder row = new StringBuilder("<tr><th scope=\"row\">")
                    .append(escape(names.get(key))).append("</th>");
            for (int i = 0; i < metrics.length; i++) {
                row.append(valueCell(metrics[i], limits.get(i), results.getValueForMetric(metrics[i], key)));
            }
            line(row.append("</tr>").toString());
        }
        line("</tbody>");
        footer(results, metrics);
        line("</table>");
        line("</div>");
        line("</section>");
    }

    // The thresholds of the metric in the profile; none for a metric the profile does not have
    private List<Limit> limitsOf(final Metric metric) {
        final MetricInstance instance = profile.getMetricInstance(metric);
        return instance == null ? List.of() : ThresholdResolver.effectiveLimits(instance);
    }

    private static String valueCell(final Metric metric, final List<Limit> limits, final @Nullable Double value) {
        if (value == null) {
            return "<td class=\"num empty\"><span aria-hidden=\"true\">" + NO_VALUE_MARK + "</span><span class=\"sr\">"
                    + escape(MetroBundle.message("html.no.value")) + "</span></td>";
        }
        final String text = escape(MetricValueFormat.format(metric, value));
        final Assessment assessment = ThresholdResolver.assess(limits, value);
        if (!assessment.severity().isProblem()) {
            return "<td class=\"num\">" + text + "</td>";
        }
        final Limit crossed = Objects.requireNonNull(assessment.crossed());
        final Crossing crossing = new Crossing(metric, value, crossed, assessment.severity(),
                Crossing.excess(value, crossed));
        return "<td class=\"num " + cssClass(assessment.severity()) + "\" title=\""
                + escape(HotSpotTexts.crossing(crossing)) + "\">" + marker(assessment.severity(), false) + text
                + "</td>";
    }

    // The Total and Average rows of the table, when some metric has a value for them
    private void footer(final MetricsResult results, final Metric[] metrics) {
        final boolean hasTotal = Arrays.stream(metrics).anyMatch(metric -> results.getTotalForMetric(metric) != null);
        final boolean hasAverage = Arrays.stream(metrics)
                .anyMatch(metric -> results.getAverageForMetric(metric) != null);
        if (!hasTotal && !hasAverage) {
            return;
        }
        line("<tfoot>");
        if (hasTotal) {
            summaryRow("ui.table.row-total", metrics, metric -> results.getTotalForMetric(metric), false);
        }
        if (hasAverage) {
            summaryRow("ui.table.row-mean", metrics, metric -> results.getAverageForMetric(metric), true);
        }
        line("</tfoot>");
    }

    private void summaryRow(final String nameKey, final Metric[] metrics,
                            final Function<Metric, @Nullable Double> value, final boolean average) {
        final StringBuilder row = new StringBuilder("<tr><th scope=\"row\">")
                .append(escape(MetroBundle.message(nameKey))).append("</th>");
        for (Metric metric : metrics) {
            final Double v = value.apply(metric);
            row.append("<td class=\"num\">").append(v == null ? "" : escape(MetricValueFormat.format(metric, v, average)))
                    .append("</td>");
        }
        line(row.append("</tr>").toString());
    }
}
