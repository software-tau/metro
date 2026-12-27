package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptances;
import stau.metro.core.MetricLevel;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.PluginVersion;
import stau.metro.thresholds.Severity;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.List;
import java.util.Objects;

/// Writes a run as one self-contained HTML file, for who does not have the IDE: a header (project, scope, profile, date
/// and plugin version), the figures of the run, the Summary with the hot spots ([HtmlSummary]), the map of the classes
/// ([HtmlMap]), a table per level with the cells colored by the thresholds of the profile ([HtmlTables]) and what each
/// metric measures ([HtmlMetrics]).
///
/// The file loads nothing: the style and the script are inside it ([HtmlResources]), and a Content-Security-Policy turns
/// off every request to the network and every script but that one. The script adds the filters, the sort and the state in
/// the address; where it does not run, as on a CI server that blocks scripts, the report has everything but those
/// controls, which only the script writes. A server that blocks the style too shows it as a plain document.
///
/// It follows the light or dark mode of the system. Colour is never the only sign of a level: a cell beyond a threshold
/// also has a marker and, for a screen reader, the word Warning or Error. The text is in the language of the plugin, with
/// the values formatted as in the results tables; every text that is not markup (names of elements, project, profile,
/// scope, metrics) is escaped. The same run gives the same file, byte by byte.
///
/// The Summary leaves out the values that an acceptance of the project covers, as the Summary tab does by default, and
/// says how many elements it leaves out for that.
///
/// A report of only the rows shown has the tables and not the figures, the Summary and the map, which are of the whole
/// run, and one of only the Summary has no tables; the header then says which it is.
@NonNls
public class HtmlExporter implements Exporter {

    private final MetricsRun run;
    private final MetricsProfile profile;
    private final ExportContent content;
    private final Acceptances acceptances;
    private final ChangeFrequency frequency;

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
        final String style = HtmlResources.style();
        final String script = HtmlResources.script();
        final HtmlReport report = new HtmlReport(run, profile, content, acceptances, frequency);
        final HtmlMap map = content.isOfShownRows() ? null : HtmlMap.of(report);
        head(writer, style, HtmlResources.contentSecurityPolicy(script));
        Exporter.line(writer, "<body>");
        header(writer, profileName, timestamp);
        if (!content.isOfShownRows()) {
            figures(writer, report);
        }
        navigation(writer, report, map != null);
        Exporter.line(writer, "<main>");
        if (!content.isOfShownRows()) {
            new HtmlSummary(report).write(writer);
        }
        if (map != null) {
            map.write(writer);
        }
        if (content.hasTables()) {
            new HtmlTables(report).write(writer);
        }
        HtmlMetrics.write(writer, report);
        Exporter.line(writer, "</main>");
        Exporter.line(writer, "<script type=\"application/json\" id=\"report-texts\">" + HtmlResources.texts()
                + "</script>");
        writer.print("<script>" + script + "</script>\n");
        Exporter.line(writer, "</body>");
        Exporter.line(writer, "</html>");
        writer.flush();
        Exporter.checkWritten(writer);
    }

    private void head(final PrintWriter out, final String style, final String policy) {
        final String title = MetroBundle.message("html.title");
        final String projectName = run.getProjectName();
        Exporter.line(out, "<!DOCTYPE html>");
        Exporter.line(out, "<html lang=\"" + escape(StauLocale.current().getLanguage()) + "\">");
        Exporter.line(out, "<head>");
        Exporter.line(out, "<meta charset=\"utf-8\">");
        Exporter.line(out, "<meta http-equiv=\"Content-Security-Policy\" content=\"" + policy + "\">");
        Exporter.line(out, "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">");
        Exporter.line(out, "<meta name=\"color-scheme\" content=\"light dark\">");
        Exporter.line(out, "<title>" + escape(projectName == null ? title : title + " - " + projectName) + "</title>");
        out.print("<style>\n" + style + "</style>\n");
        Exporter.line(out, "</head>");
    }

    private void header(final PrintWriter out, final String profileName, final String timestamp) {
        Exporter.line(out, "<header>");
        Exporter.line(out, "<h1>" + HtmlReport.text("html.title") + "</h1>");
        Exporter.line(out, "<dl class=\"meta\">");
        if (run.getProjectName() != null) {
            meta(out, "html.header.project", run.getProjectName());
        }
        if (run.getScopeName() != null) {
            meta(out, "html.header.scope", run.getScopeName());
        }
        meta(out, "html.header.profile", profileName);
        meta(out, "html.header.date", timestamp);
        meta(out, "html.header.version", PluginVersion.get());
        if (content != ExportContent.ALL) {
            meta(out, "html.header.content", MetroBundle.message(switch (content) {
                case SHOWN_HOT_SPOTS -> "html.content.shown-hot-spots";
                case SUMMARY -> "html.content.summary";
                default -> "html.content.shown-rows";
            }));
        }
        Exporter.line(out, "</dl>");
        for (String incomplete : HotSpotTexts.incompleteMetrics(run, null)) {
            Exporter.line(out, "<p class=\"notice\">" + escape(incomplete) + "</p>");
        }
        Exporter.line(out, "</header>");
    }

    private static void meta(final PrintWriter out, final String key, final String value) {
        Exporter.line(out, "<div><dt>" + HtmlReport.text(key) + "</dt><dd>" + escape(value) + "</dd></div>");
    }

    // The counts of the run and, for each level, those of its elements with a bar of what part of them are hot spots
    private static void figures(final PrintWriter out, final HtmlReport report) {
        Exporter.line(out, "<section class=\"figures\" aria-label=\"" + HtmlReport.text("html.figures") + "\">");
        Exporter.line(out, "<dl>");
        figure(out, "html.figures.elements", report.hotSpots.elementCount(), Severity.NONE);
        final boolean judged = report.hotSpots.hasThresholds();
        if (judged) {
            final int errors = report.hotSpots.errorCount();
            final int all = report.hotSpots.hotSpots().size();
            figure(out, "html.figures.hot-spots", all, Severity.NONE);
            figure(out, "html.figures.errors", errors, Severity.ERROR);
            figure(out, "html.figures.warnings", all - errors, Severity.WARNING);
            if (report.hotSpots.acceptedCount() > 0) {
                figure(out, "html.figures.accepted", report.hotSpots.acceptedCount(), Severity.NONE);
            }
        }
        Exporter.line(out, "</dl>");
        Exporter.line(out, "<table>");
        Exporter.line(out, "<thead><tr><th scope=\"col\">" + HtmlReport.text("summary.column.category") + "</th>"
                + (judged ? "<td class=\"share\" aria-hidden=\"true\"></td>" : "")
                + "<th scope=\"col\">" + HtmlReport.text("html.figures.level-elements") + "</th>"
                + (judged ? figureHeader("html.figures.errors", Severity.ERROR)
                + figureHeader("html.figures.warnings", Severity.WARNING) : "") + "</tr></thead>");
        Exporter.line(out, "<tbody>");
        for (MetricLevel level : report.levels()) {
            levelFigures(out, report, level, judged);
        }
        Exporter.line(out, "</tbody>");
        Exporter.line(out, "</table>");
        Exporter.line(out, "</section>");
    }

    private static void figure(final PrintWriter out, final String key, final int count, final Severity severity) {
        Exporter.line(out, "<div><dt" + (severity.isProblem() ? " class=\"" + HtmlReport.cssClass(severity) + "\">"
                + HtmlReport.mark(severity) : ">") + HtmlReport.text(key) + "</dt><dd>"
                + escape(NumberTexts.formatCount(count)) + "</dd></div>");
    }

    private static String figureHeader(final String key, final Severity severity) {
        return "<th scope=\"col\" class=\"" + HtmlReport.cssClass(severity) + "\">" + HtmlReport.mark(severity)
                + HtmlReport.text(key) + "</th>";
    }

    private static void levelFigures(final PrintWriter out, final HtmlReport report, final MetricLevel level,
                                     final boolean judged) {
        final int all = report.keysOf(level).size();
        final List<HotSpot> hotSpots = report.hotSpots.hotSpots().stream()
                .filter(hotSpot -> hotSpot.level() == level).toList();
        final int errors = (int) hotSpots.stream().filter(hotSpot -> hotSpot.severity() == Severity.ERROR).count();
        final int warnings = hotSpots.size() - errors;
        final String name = escape(LevelNames.pluralName(level));
        final StringBuilder row = new StringBuilder("<tr><th scope=\"row\">").append(report.hasTable(level)
                ? "<a href=\"#" + HtmlReport.anchor(level) + "\">" + name + "</a>" : name).append("</th>");
        if (judged) {
            // only a drawing of the numbers beside it
            row.append("<td class=\"share\" aria-hidden=\"true\"><div>").append(part("error", errors))
                    .append(part("warning", warnings)).append(part("rest", all - errors - warnings))
                    .append("</div></td>");
        }
        row.append("<td>").append(escape(NumberTexts.formatCount(all))).append("</td>");
        if (judged) {
            row.append("<td>").append(escape(NumberTexts.formatCount(errors))).append("</td><td>")
                    .append(escape(NumberTexts.formatCount(warnings))).append("</td>");
        }
        Exporter.line(out, row.append("</tr>").toString());
    }

    private static String part(final String cssClass, final int count) {
        return count == 0 ? "" : "<i class=\"" + cssClass + "\" style=\"flex-grow:" + count + "\"></i>";
    }

    private void navigation(final PrintWriter out, final HtmlReport report, final boolean hasMap) {
        // the script puts the filters beside the links
        Exporter.line(out, "<div id=\"report-bar\">");
        Exporter.line(out, "<nav aria-label=\"" + HtmlReport.text("html.nav") + "\">");
        Exporter.line(out, "<ul>");
        if (!content.isOfShownRows()) {
            link(out, "summary", MetroBundle.message("summary.tab"));
        }
        if (hasMap) {
            link(out, HtmlMap.ANCHOR, MetroBundle.message("html.map"));
        }
        for (MetricLevel level : report.levels()) {
            if (report.hasTable(level)) {
                link(out, HtmlReport.anchor(level), LevelNames.longName(level));
            }
        }
        link(out, HtmlMetrics.ANCHOR, MetroBundle.message("html.metrics"));
        Exporter.line(out, "</ul>");
        Exporter.line(out, "</nav>");
        Exporter.line(out, "</div>");
    }

    private static void link(final PrintWriter out, final String anchor, final String text) {
        Exporter.line(out, "<li><a href=\"#" + anchor + "\">" + escape(text) + "</a></li>");
    }
}
