package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;

import java.io.IOException;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.util.Objects;

/// Writes a run as CSV: a first line with the profile name and the time stamp, then, for each level with values, a
/// header (the name of the level and the abbreviation of each metric), a line per measured object and a blank line.
/// The text does not depend on the language or the locale of the IDE: values are plain decimal numbers.
public class CSVExporter implements Exporter {

    private final MetricsRun run;

    public CSVExporter(final MetricsRun run) {
        this.run = run;
    }

    /// Quotes a field that has a comma, a quote or a line break, and neutralises one a spreadsheet would take for a
    /// formula (it starts with `=`, `+`, `-`, `@`, a tab or a carriage return) by putting a `'` before it.
    static String escape(final String s) {
        final String text = !s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0 ? "'" + s : s;
        if (text.indexOf(',') >= 0 || text.indexOf('"') >= 0 || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
            return '"' + text.replace("\"", "\"\"") + '"';
        }
        return text;
    }

    @Override
    public void export(final PrintWriter writer) throws IOException {
        writer.println(escape(Objects.requireNonNull(run.getProfileName())) + ','
                + escape(Objects.requireNonNull(run.getTimestamp()).toString()));
        for (MetricLevel level : MetricLevel.values()) {
            final MetricsResult results = run.getResults(level);
            final Metric[] metrics = results.getMetrics();
            if (metrics.length == 0) {
                continue;
            }
            final StringBuilder header = new StringBuilder(level.exportName());
            for (Metric metric : metrics) {
                header.append(',').append(escape(metric.getAbbreviation()));
            }
            writer.println(header);
            for (String measured : results.getMeasuredObjects()) {
                final StringBuilder line = new StringBuilder(escape(measured));
                for (Metric metric : metrics) {
                    final Double value = results.getValueForMetric(metric, measured);
                    line.append(',').append(value == null ? "n/a" : format(metric, value));
                }
                writer.println(line);
            }
            writer.println();
        }
        writer.flush();
        Exporter.checkWritten(writer);
    }

    // A plain decimal: no grouping, no exponent, '.' as separator, whatever the locale
    private static @NonNls @NotNull String format(final Metric metric, final double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return Double.toString(value);
        }
        final Aggregation aggregation = metric.getAggregation();
        if (aggregation == Aggregation.SUM || aggregation == Aggregation.NONE && value == Math.rint(value)) {
            return new BigDecimal(value).toBigInteger().toString();
        }
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }
}
