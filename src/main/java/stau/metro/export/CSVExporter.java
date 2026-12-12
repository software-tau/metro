package stau.metro.export;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Aggregation;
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

import java.io.IOException;
import java.io.PrintWriter;
import java.util.Locale;
import java.util.Objects;

/// Writes a run as CSV: a first line with the profile name and the time stamp, then, for each level with values, a
/// header (the name of the level and the abbreviation of each metric), a line per measured object and a blank line.
/// The header of a ratio metric ends in " (fraction)", because its values are fractions (0.25), not percentages as in
/// the tool window. The [CsvOptions] choose the separator, a byte order mark at the start and a second header line
/// with the identifier of each metric (its first field is "id"). The text does not depend on the language or the
/// locale of the IDE: values are plain decimal numbers, and the words in the header are the same in every language.
///
/// With [ExportContent#SUMMARY] the file has the first line and then, instead of the tables, the hot spots: a header
/// (`Element`, `Level`, `Metric`, `Severity`, `Value`, `Side`, `Limit` and `Excess`) and a line for each metric of
/// each element that is beyond a threshold, the worst elements first. `Metric` is the id of the metric, `Severity`
/// is `warning` or `error`, `Side` is `above` or `below`, the value and the limit are in the units of the metric (a
/// ratio is a fraction) and `Excess` is the relative excess over the limit. The values that an acceptance of the
/// project covers are left out, as the Summary leaves them out by default.
public class CSVExporter implements Exporter {

    static final String FRACTION_SUFFIX = " (fraction)";
    static final String ID_LABEL = "id";
    private static final char BYTE_ORDER_MARK = '﻿';

    private static final String[] SUMMARY_HEADER =
            {"Element", "Level", "Metric", "Severity", "Value", "Side", "Limit", "Excess"};

    private final MetricsRun run;
    private final CsvOptions options;
    private final ExportContent content;
    private final @Nullable MetricsProfile profile;
    private final Acceptances acceptances;

    public CSVExporter(final MetricsRun run) {
        this(run, CsvOptions.DEFAULT);
    }

    public CSVExporter(final MetricsRun run, final CsvOptions options) {
        this(run, options, ExportContent.ALL, null);
    }

    /// @param run     for [ExportContent#SHOWN_ROWS], the run without the rows the tables hide
    /// @param profile the profile the run was calculated with, which finds the hot spots of [ExportContent#SUMMARY];
    ///                it may be `null` for the other contents
    public CSVExporter(final MetricsRun run, final CsvOptions options, final ExportContent content,
                       final @Nullable MetricsProfile profile) {
        this(run, options, content, profile, Acceptances.NONE);
    }

    /// @param run         for [ExportContent#SHOWN_ROWS], the run without the rows the tables hide
    /// @param profile     the profile the run was calculated with, which finds the hot spots of
    ///                    [ExportContent#SUMMARY]; it may be `null` for the other contents
    /// @param acceptances the acceptances of the project, whose values the hot spots leave out
    public CSVExporter(final MetricsRun run, final CsvOptions options, final ExportContent content,
                       final @Nullable MetricsProfile profile, final @NotNull Acceptances acceptances) {
        this.acceptances = acceptances;
        this.run = run;
        this.options = options;
        this.content = content;
        this.profile = profile;
        if (content == ExportContent.SUMMARY && profile == null) {
            throw new IllegalArgumentException("The Summary needs the profile of the run");
        }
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
        Exporter.line(writer, escape(Objects.requireNonNull(run.getProfileName()), separator) + separator
                + escape(Objects.requireNonNull(run.getTimestamp()).toString(), separator));
        if (content == ExportContent.SUMMARY) {
            summary(writer, separator);
        } else {
            tables(writer, separator);
        }
        writer.flush();
        Exporter.checkWritten(writer);
    }

    private void tables(final PrintWriter writer, final char separator) {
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
            Exporter.line(writer, header);
            if (options.metricIds()) {
                final StringBuilder ids = new StringBuilder(ID_LABEL);
                for (Metric metric : metrics) {
                    ids.append(separator).append(escape(metric.getId(), separator));
                }
                Exporter.line(writer, ids);
            }
            for (String measured : results.getMeasuredObjects()) {
                final StringBuilder line = new StringBuilder(escape(measured, separator));
                for (Metric metric : metrics) {
                    final Double value = results.getValueForMetric(metric, measured);
                    line.append(separator).append(value == null ? "n/a" : ExportNumbers.value(metric, value));
                }
                Exporter.line(writer, line);
            }
            Exporter.line(writer, "");
        }
    }

    // The hot spots, a line per crossing, in the order of the Summary
    private void summary(final PrintWriter writer, final char separator) {
        final HotSpotReport report =
                HotSpotFinder.find(run, null, Objects.requireNonNull(profile), acceptances, false);
        Exporter.line(writer, String.join(String.valueOf(separator), SUMMARY_HEADER));
        for (HotSpot hotSpot : report.hotSpots()) {
            for (Crossing crossing : hotSpot.crossings()) {
                // The numbers are not escaped: a negative one is not a formula
                Exporter.line(writer, String.join(String.valueOf(separator),
                        escape(hotSpot.element(), separator), hotSpot.level().exportName(),
                        escape(crossing.metric().getId(), separator),
                        crossing.severity().name().toLowerCase(Locale.ROOT),
                        ExportNumbers.value(crossing.metric(), crossing.value()),
                        crossing.limit().side().name().toLowerCase(Locale.ROOT),
                        ExportNumbers.decimal(crossing.limit().value()), ExportNumbers.decimal(crossing.excess())));
            }
        }
        Exporter.line(writer, "");
    }
}
