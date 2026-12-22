package stau.metro.export;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.baseline.Acceptances;
import stau.metro.hotspots.HotSpotFinder;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.PluginVersion;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/// Writes a run as XML, after the XML declaration (UTF-8): a `METRICS` element with the profile, the time stamp, the
/// plugin version and, when known, the project and the scope, and a `METRIC` element for each metric with a value,
/// each with a `VALUE` per measured object. A `METRIC` has the stable identifier of the metric (`id`), the export name
/// of its level (`category`) and its abbreviation, which do not depend on the language of the IDE, and its display
/// name (`name`), which does: it is there for compatibility and for people, and a script should read `id`. The
/// abbreviation is repeated at every level, so only `id` and `category` together identify a metric.
///
/// An export of less than everything says so in the root with `content`: `shown-rows` (the same elements, only the
/// rows the tables showed) or `summary`, which has, instead of the `METRIC` elements, a `HOTSPOT` for each element
/// beyond a threshold, worst first (`category`, `measured` and the worst `severity`), with a `CROSSING` for each of
/// its metrics: `id`, `abbreviation`, `value`, `severity` (`warning` or `error`), `side` (`above` or `below`) and
/// `limit` of the threshold it crosses, in the units of the metric (a ratio is a fraction), and the relative
/// `excess` over it, written as the `value` of a `VALUE` is. The values that an acceptance of the project covers are
/// left out of the hot spots, as the Summary leaves them out by default.
public class XMLExporter implements Exporter {

    // What is not a Char of XML 1.0: the control characters but tab and line ends, a surrogate without its pair, and
    // U+FFFE and U+FFFF
    private static final Pattern NOT_IN_XML =
            Pattern.compile("[^\\t\\n\\r\\x{20}-\\x{D7FF}\\x{E000}-\\x{FFFD}\\x{10000}-\\x{10FFFF}]");

    private final MetricsRun run;
    private final ExportContent content;
    private final @Nullable MetricsProfile profile;
    private final Acceptances acceptances;

    public XMLExporter(final MetricsRun run) {
        this(run, ExportContent.ALL, null);
    }

    /// @param run     for [ExportContent#SHOWN_ROWS], the run without the rows the tables hide
    /// @param profile the profile the run was calculated with, which finds the hot spots of [ExportContent#SUMMARY];
    ///                it may be `null` for the other contents
    public XMLExporter(final MetricsRun run, final ExportContent content, final @Nullable MetricsProfile profile) {
        this(run, content, profile, Acceptances.NONE);
    }

    /// @param run         for [ExportContent#SHOWN_ROWS], the run without the rows the tables hide
    /// @param profile     the profile the run was calculated with, which finds the hot spots of
    ///                    [ExportContent#SUMMARY]; it may be `null` for the other contents
    /// @param acceptances the acceptances of the project, whose values the hot spots leave out
    public XMLExporter(final MetricsRun run, final ExportContent content, final @Nullable MetricsProfile profile,
                       final @NotNull Acceptances acceptances) {
        this.acceptances = acceptances;
        this.run = run;
        this.content = content;
        this.profile = profile;
        if (content == ExportContent.SUMMARY && profile == null) {
            throw new IllegalArgumentException("The Summary needs the profile of the run");
        }
    }

    @Override
    public void export(@NonNls final PrintWriter writer) throws IOException {
        final String profileName = Objects.requireNonNull(run.getProfileName());
        final StringBuilder root = new StringBuilder("<METRICS profile=\"" + escape(profileName) + "\" timestamp=\""
                + escape(Objects.requireNonNull(run.getTimestamp()).toString()) + "\" version=\""
                + escape(PluginVersion.get()) + "\"");
        appendIfKnown(root, "project", run.getProjectName());
        appendIfKnown(root, "scope", run.getScopeName());
        if (content != ExportContent.ALL) {
            appendIfKnown(root, "content", content.exportName());
        }
        Exporter.line(writer, "<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
        Exporter.line(writer, root.append('>'));
        if (content == ExportContent.SUMMARY) {
            hotSpots(writer);
        } else {
            metrics(writer);
        }
        Exporter.line(writer, "</METRICS>");
        writer.flush();
        Exporter.checkWritten(writer);
    }

    private void metrics(final PrintWriter writer) {
        for (MetricLevel level : MetricLevel.values()) {
            final MetricsResult results = run.getResults(level);
            final String[] measuredObjects = results.getMeasuredObjects();
            for (Metric metric : results.getMetrics()) {
                Exporter.line(writer, "\t<METRIC id=\"" + escape(metric.getId()) + "\" category=\""
                        + escape(level.exportName()) + "\" name=\""
                        + escape(metric.getDisplayName()) + "\" abbreviation=\""
                        + escape(metric.getAbbreviation()) + "\">");
                for (String measured : measuredObjects) {
                    final Double value = results.getValueForMetric(metric, measured);
                    if (value != null) {
                        Exporter.line(writer, "\t\t<VALUE measured=\"" + escape(measured) + "\" value=\""
                                + Double.toString(value) + "\"/>");
                    }
                }
                Exporter.line(writer, "\t</METRIC>");
            }
        }
    }

    private void hotSpots(final PrintWriter writer) {
        final HotSpotReport report =
                HotSpotFinder.find(run, null, Objects.requireNonNull(profile), acceptances, false);
        for (HotSpot hotSpot : report.hotSpots()) {
            Exporter.line(writer, "\t<HOTSPOT category=\"" + escape(hotSpot.level().exportName()) + "\" measured=\""
                    + escape(hotSpot.element()) + "\" severity=\"" + lower(hotSpot.severity()) + "\">");
            for (Crossing crossing : hotSpot.crossings()) {
                final Metric metric = crossing.metric();
                Exporter.line(writer, "\t\t<CROSSING id=\"" + escape(metric.getId()) + "\" abbreviation=\""
                        + escape(metric.getAbbreviation()) + "\" value=\""
                        + Double.toString(crossing.value()) + "\" severity=\""
                        + lower(crossing.severity()) + "\" side=\"" + lower(crossing.limit().side())
                        + "\" limit=\"" + Double.toString(crossing.limit().value()) + "\" excess=\""
                        + Double.toString(crossing.excess()) + "\"/>");
            }
            Exporter.line(writer, "\t</HOTSPOT>");
        }
    }

    private static String lower(final Enum<?> constant) {
        return constant.name().toLowerCase(Locale.ROOT);
    }

    private static void appendIfKnown(final StringBuilder xml, @NonNls final String name, final String value) {
        if (value != null) {
            xml.append(' ').append(name).append("=\"").append(escape(value)).append('"');
        }
    }

    // A name between backticks in Kotlin can have a character that XML 1.0 does not allow, not even escaped, such as a
    // control one: it becomes the replacement character, so that the file can be read
    private static String escape(final String s) {
        return StringUtil.escapeXmlEntities(NOT_IN_XML.matcher(s).replaceAll("\uFFFD"));
    }
}
