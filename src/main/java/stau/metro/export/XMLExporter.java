package stau.metro.export;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NonNls;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.Objects;

/// Writes a run as XML: a `METRICS` element with the profile and the time stamp, and a `METRIC` element for each
/// metric with a value (its name, abbreviation and category, the export name of its level), each with a `VALUE` per
/// measured object. The language of the IDE does not change it.
public class XMLExporter implements Exporter {

    private final MetricsRun run;

    public XMLExporter(final MetricsRun run) {
        this.run = run;
    }

    @Override
    public void export(@NonNls final PrintWriter writer) throws IOException {
        final String profile = Objects.requireNonNull(run.getProfileName());
        writer.println("<METRICS profile=\"" + escape(profile) + "\" timestamp=\""
                + escape(Objects.requireNonNull(run.getTimestamp()).toString()) + "\">");
        for (MetricLevel level : MetricLevel.values()) {
            final MetricsResult results = run.getResults(level);
            final String[] measuredObjects = results.getMeasuredObjects();
            for (Metric metric : results.getMetrics()) {
                writer.println("\t<METRIC category=\"" + escape(level.exportName()) + "\" name=\""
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

    private static String escape(final String s) {
        return StringUtil.escapeXmlEntities(s);
    }
}
