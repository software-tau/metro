package stau.metro.export;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NonNls;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.SnapshotFile;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.Objects;

/// Writes a run as XML, after the XML declaration (UTF-8): a `METRICS` element with the profile, the time stamp, the
/// plugin version and, when known, the project and the scope, and a `METRIC` element for each metric with a value,
/// each with a `VALUE` per measured object. A `METRIC` has the stable identifier of the metric (`id`), the export name
/// of its level (`category`) and its abbreviation, which do not depend on the language of the IDE, and its display
/// name (`name`), which does: it is there for compatibility and for people, and a script should read `id`. The
/// abbreviation is repeated at every level, so only `id` and `category` together identify a metric.
public class XMLExporter implements Exporter {

    private final MetricsRun run;

    public XMLExporter(final MetricsRun run) {
        this.run = run;
    }

    @Override
    public void export(@NonNls final PrintWriter writer) throws IOException {
        final String profile = Objects.requireNonNull(run.getProfileName());
        final StringBuilder root = new StringBuilder("<METRICS profile=\"" + escape(profile) + "\" timestamp=\""
                + escape(Objects.requireNonNull(run.getTimestamp()).toString()) + "\" version=\""
                + escape(SnapshotFile.pluginVersion()) + "\"");
        appendIfKnown(root, "project", run.getProjectName());
        appendIfKnown(root, "scope", run.getScopeName());
        writer.println("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
        writer.println(root.append('>'));
        for (MetricLevel level : MetricLevel.values()) {
            final MetricsResult results = run.getResults(level);
            final String[] measuredObjects = results.getMeasuredObjects();
            for (Metric metric : results.getMetrics()) {
                writer.println("\t<METRIC id=\"" + escape(metric.getId()) + "\" category=\""
                        + escape(level.exportName()) + "\" name=\""
                        + escape(metric.getDisplayName()) + "\" abbreviation=\""
                        + escape(metric.getAbbreviation()) + "\">");
                for (String measured : measuredObjects) {
                    final Double value = results.getValueForMetric(metric, measured);
                    if (value != null) {
                        writer.println("\t\t<VALUE measured=\"" + escape(measured) + "\" value=\""
                                + Double.toString(value) + "\"/>");
                    }
                }
                writer.println("\t</METRIC>");
            }
        }
        writer.println("</METRICS>");
        writer.flush();
        Exporter.checkWritten(writer);
    }

    private static void appendIfKnown(final StringBuilder xml, @NonNls final String name, final String value) {
        if (value != null) {
            xml.append(' ').append(name).append("=\"").append(escape(value)).append('"');
        }
    }

    private static String escape(final String s) {
        return StringUtil.escapeXmlEntities(s);
    }
}
