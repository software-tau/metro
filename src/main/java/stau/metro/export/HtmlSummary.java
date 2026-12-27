package stau.metro.export;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.frequency.FrequencyTexts;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.DesignSmell;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotGroup;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.hotspots.SmellTexts;
import stau.metro.thresholds.Severity;

import java.io.PrintWriter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The Summary of an HTML report: the hot spots as the tab shows them, worst first with the methods under their class,
/// each with what is beyond a threshold in words; or, without any, what the tab says then. Each class with its methods
/// is a `tbody`, so that the script sorts and filters them together.
@NonNls
final class HtmlSummary {

    private final HtmlReport report;
    private final boolean withSmells;
    private final boolean withCommits;
    // The place of each excess from the smallest to the largest, as a percentage and a plain distance do not compare
    private final Map<Crossing, Integer> excessOrder = new HashMap<>();

    HtmlSummary(final @NotNull HtmlReport report) {
        this.report = report;
        withSmells = !SmellTexts.count(report.hotSpots.hotSpots()).isEmpty();
        withCommits = !report.frequency.isEmpty();
        final List<Crossing> smallestFirst = report.hotSpots.hotSpots().stream().map(HotSpot::mostExceeded)
                .sorted(Crossing.LARGEST_EXCESS_FIRST.reversed()).toList();
        int place = 0;
        Crossing previous = null;
        for (Crossing crossing : smallestFirst) {
            if (previous == null || Crossing.LARGEST_EXCESS_FIRST.compare(previous, crossing) != 0) {
                place++;
            }
            excessOrder.put(crossing, place);
            previous = crossing;
        }
    }

    void write(final @NotNull PrintWriter out) {
        Exporter.line(out, "<section aria-labelledby=\"summary\">");
        Exporter.line(out, "<h2 id=\"summary\">" + HtmlReport.text("summary.tab") + "</h2>");
        if (!report.hotSpots.hasThresholds() || report.hotSpots.hotSpots().isEmpty()) {
            Exporter.line(out, "<p>" + HtmlExporter.escape(HotSpotTexts.emptySummary(report.hotSpots)) + "</p>");
        } else {
            introduction(out);
            table(out);
        }
        Exporter.line(out, "</section>");
    }

    private void introduction(final PrintWriter out) {
        // how many there are, of how many elements, is in the figures of the run, just above
        final String accepted = HotSpotTexts.accepted(report.hotSpots);
        if (accepted != null) {
            Exporter.line(out, "<p>" + HtmlExporter.escape(StringUtil.capitalize(accepted)) + "</p>");
        }
        Exporter.line(out, "<p class=\"note\">" + HtmlReport.text("summary.global.hint") + "</p>");
        if (withCommits) {
            // what the tooltips of the Summary tab say
            Exporter.line(out, "<p class=\"note\">" + HtmlExporter.escape(FrequencyTexts.commitsMeaning(report.frequency))
                    + " " + HtmlReport.text("summary.priority.meaning") + "</p>");
        }
        final Set<DesignSmell> smells = SmellTexts.count(report.hotSpots.hotSpots()).keySet();
        if (!smells.isEmpty()) {
            // the rules of the smells found; the values of each element are in the title of its cell
            Exporter.line(out, "<ul class=\"note\">");
            smells.forEach(smell ->
                    Exporter.line(out, "<li>" + HtmlExporter.escape(SmellTexts.rule(smell)) + "</li>"));
            Exporter.line(out, "</ul>");
        }
    }

    private void table(final PrintWriter out) {
        Exporter.line(out, "<div class=\"scroll\" role=\"region\" tabindex=\"0\" aria-labelledby=\"summary\">");
        Exporter.line(out, "<table class=\"hot-spots\">");
        Exporter.line(out, "<thead><tr><th scope=\"col\" data-sort=\"number\">" + HtmlReport.text("html.column.severity")
                + "</th>" + header("summary.column.element") + header("summary.column.category")
                + (withSmells ? header("summary.column.smells") : "") + numberHeader("summary.column.excess")
                + (withCommits ? numberHeader("summary.column.commits") + numberHeader("summary.column.priority") : "")
                + numberHeader("summary.column.count") + header("summary.column.explanation") + "</tr></thead>");
        for (HotSpotGroup group : report.groups) {
            Exporter.line(out, "<tbody>");
            Exporter.line(out, row(group.level(), group.element(), report.nameOf(group.level(), group.element()),
                    group.hotSpot(), withSmells ? smellsCell(SmellTexts.names(group), SmellTexts.explanations(group)) : "",
                    explanation(group.hotSpot(), group.methods()), false));
            for (HotSpot method : group.methods()) {
                Exporter.line(out, row(method.level(), method.element(),
                        HotSpotGroups.nameIn(method.element(), group.element()), method,
                        withSmells ? smellsCell(SmellTexts.names(method.smells()),
                                SmellTexts.explanations(method.smells())) : "",
                        explanation(method, List.of()), true));
            }
            Exporter.line(out, "</tbody>");
        }
        Exporter.line(out, "</table>");
        Exporter.line(out, "</div>");
    }

    private static String header(final String key) {
        return "<th scope=\"col\">" + HtmlReport.text(key) + "</th>";
    }

    private static String numberHeader(final String key) {
        return "<th scope=\"col\" class=\"num\">" + HtmlReport.text(key) + "</th>";
    }

    // The names of the smells, with the values that show each one in the title, a line for each
    private static String smellsCell(final String names, final List<String> explanations) {
        return (explanations.isEmpty() ? "<td>" : "<td title=\""
                + HtmlExporter.escape(String.join("\n", explanations)) + "\">") + HtmlExporter.escape(names) + "</td>";
    }

    // Each metric beyond a threshold on a line, the worst first, and then the count of the methods of a class. A list
    // when there are several, so that a screen reader says how many
    private static String explanation(final @Nullable HotSpot hotSpot, final List<HotSpot> methods) {
        final StringBuilder items = new StringBuilder();
        int count = 0;
        if (hotSpot != null) {
            for (Crossing crossing : hotSpot.crossings()) {
                items.append("<li>").append(HtmlExporter.escape(
                        HtmlReport.inWords(crossing, hotSpot.acceptanceOf(crossing)))).append("</li>");
                count++;
            }
        }
        if (!methods.isEmpty()) {
            items.append("<li>").append(HtmlExporter.escape(HotSpotTexts.methods(methods))).append("</li>");
            count++;
        }
        return count == 1 ? items.substring("<li>".length(), items.length() - "</li>".length())
                : "<ul>" + items + "</ul>";
    }

    // A class listed only for its methods has no hot spot of its own: no severity, excess, commits or count
    private String row(final MetricLevel level, final String key, final String name, final @Nullable HotSpot hotSpot,
                       final String smellsCell, final String explanation, final boolean child) {
        final StringBuilder row = new StringBuilder("<tr");
        if (hotSpot == null) {
            row.append("><td></td>");
        } else {
            final Severity severity = hotSpot.severity();
            row.append(" data-severity=\"").append(HtmlReport.cssClass(severity)).append("\"><td class=\"")
                    .append(HtmlReport.cssClass(severity)).append("\" data-value=\"").append(severity.ordinal())
                    .append("\">").append(HtmlReport.mark(severity))
                    .append(HtmlExporter.escape(HotSpotTexts.severity(severity))).append("</td>");
        }
        final String shown = HtmlExporter.escape(name);
        row.append("<th scope=\"row\"").append(child ? " class=\"child\"" : "").append(">")
                .append(report.hasTable(level)
                        ? "<a href=\"#" + report.rowAnchor(level, key) + "\">" + shown + "</a>" : shown).append("</th>");
        row.append("<td>").append(HtmlExporter.escape(HotSpotTexts.level(level))).append("</td>").append(smellsCell);
        numbers(row, hotSpot);
        return row.append("<td>").append(explanation).append("</td></tr>").toString();
    }

    private void numbers(final StringBuilder row, final @Nullable HotSpot hotSpot) {
        if (hotSpot == null) {
            row.append("<td class=\"num\"></td>".repeat(withCommits ? 4 : 2));
            return;
        }
        row.append("<td class=\"num\" data-value=\"").append(excessOrder.get(hotSpot.mostExceeded())).append("\">")
                .append(HtmlExporter.escape(HotSpotTexts.excess(hotSpot.mostExceeded()))).append("</td>");
        if (withCommits) {
            final Double priority = report.frequency.priorityOf(hotSpot);
            row.append("<td class=\"num\">")
                    .append(HtmlExporter.escape(FrequencyTexts.commits(report.frequency.commitsOf(hotSpot))))
                    .append("</td><td class=\"num\"").append(priority != null && Double.isInfinite(priority)
                            ? " data-value=\"Infinity\"" : "").append(">")
                    .append(HtmlExporter.escape(FrequencyTexts.priority(priority))).append("</td>");
        }
        row.append("<td class=\"num\">").append(hotSpot.count()).append("</td>");
    }
}
