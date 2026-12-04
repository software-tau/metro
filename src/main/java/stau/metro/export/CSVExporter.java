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
/// The header of a ratio metric ends in " (fraction)", because its values are fractions (0.25), not percentages as in
/// the tool window. The [CsvOptions] choose the separator, a byte order mark at the start and a second header line
/// with the identifier of each metric (its first field is "id"). The text does not depend on the language or the
/// locale of the IDE: values are plain decimal numbers, and the words in the header are the same in every language.
public class CSVExporter implements Exporter {

    static final String FRACTION_SUFFIX = " (fraction)";
    static final String ID_LABEL = "id";
    private static final char BYTE_ORDER_MARK = '﻿';

    private final MetricsRun run;
    private final CsvOptions options;

    public CSVExporter(final MetricsRun run) {
        this(run, CsvOptions.DEFAULT);
    }

    public CSVExporter(final MetricsRun run, final CsvOptions options) {
        this.run = run;
        this.options = options;
    }

    /// [#escape(String, char)] for a comma.
    static String escape(final String s) {
        return escape(s, CsvSeparator.COMMA.character());
    }

    /// Quotes a field that has the separator, a quote or a line break, and neutralises one a spreadsheet would take
    /// for a formula (it starts with `=`, `+`, `-`, `@`, a tab or a carriage return) by putting a `'` before it.
    static String escape(final String s, final char separator) {
        final String text = !s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0 ? "'" + s : s;
        if (text.indexOf(separator) >= 0 || text.indexOf('"') >= 0 || text.indexOf('\n') >= 0
                || text.indexOf('\r') >= 0) {
            return '"' + text.replace("\"", "\"\"") + '"';
        }
        return text;
    }

    @Override
    public void export(final PrintWriter writer) throws IOException {
        final char separator = options.separator().character();
        if (options.bom()) {
            writer.print(BYTE_ORDER_MARK);
        }
        writer.println(escape(Objects.requireNonNull(run.getProfileName()), separator) + separator
                + escape(Objects.requireNonNull(run.getTimestamp()).toString(), separator));
        for (MetricLevel level : MetricLevel.values()) {
            final MetricsResult results = run.getResults(level);
            final Metric[] metrics = results.getMetrics();
            if (metrics.length == 0) {
                continue;
            }
            final StringBuilder header = new StringBuilder(level.exportName());
            for (Metric metric : metrics) {
                final String name = metric.getAbbreviation()
                        + (metric.getAggregation() == Aggregation.RATIO ? FRACTION_SUFFIX : "");
                header.append(separator).append(escape(name, separator));
            }
            writer.println(header);
            if (options.metricIds()) {
                final StringBuilder ids = new StringBuilder(ID_LABEL);
                for (Metric metric : metrics) {
                    ids.append(separator).append(escape(metric.getId(), separator));
                }
                writer.println(ids);
            }
            for (String measured : results.getMeasuredObjects()) {
                final StringBuilder line = new StringBuilder(escape(measured, separator));
                for (Metric metric : metrics) {
                    final Double value = results.getValueForMetric(metric, measured);
                    line.append(separator).append(value == null ? "n/a" : format(metric, value));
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
