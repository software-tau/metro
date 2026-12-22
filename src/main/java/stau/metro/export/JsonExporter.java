package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotFinder;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.PluginVersion;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.ThresholdResolver;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/// Writes a run as JSON, for scripts. It has nothing that depends on the language or the locale of the IDE: the
/// metrics are named by their stable id (the one of the `id` of the XML export), the levels by their export name, the
/// values are plain numbers (a ratio is a fraction, 0.25, not a percentage), the thresholds are the ones the profile
/// applies, in the units of the values, and the date is ISO 8601. The display names of the metrics, which are in the
/// language of the IDE, are not written.
///
/// The document, whose members are described in `docs/json-export.md`, has `format` (name and version of this
/// layout), `run` (project, scope, profile, date, plugin version, which [content][ExportContent] it has and the
/// metrics that failed or are partial), `metrics` (each metric with its thresholds), `levels` (the elements of each
/// level with the values and their severity) and `summary` (the hot spots). `levels` is missing from an export of
/// only the Summary, and `summary` from one of only the rows shown. The hot spots of `summary` leave out the values
/// that an acceptance of the project covers, as the Summary does by default, and have the commits that changed their
/// files when they were counted and the design smells of the element.
public class JsonExporter implements Exporter {

    /// The name of the layout, in `format.name`.
    @NonNls
    public static final String FORMAT_NAME = "stau-metro";

    /// The version of the layout, in `format.version`: it goes up when a member is removed, renamed or changes its
    /// meaning, and not when one is added.
    public static final int FORMAT_VERSION = 1;

    private final MetricsRun run;
    private final MetricsProfile profile;
    private final ExportContent content;
    private final Acceptances acceptances;
    private final ChangeFrequency frequency;

    /// An export of everything.
    ///
    /// @param profile the profile the run was calculated with: its thresholds are written and rate the values
    public JsonExporter(final @NotNull MetricsRun run, final @NotNull MetricsProfile profile) {
        this(run, profile, ExportContent.ALL);
    }

    /// @param run     for [ExportContent#SHOWN_ROWS], the run without the rows the tables hide
    /// @param profile the profile the run was calculated with: its thresholds are written and rate the values
    public JsonExporter(final @NotNull MetricsRun run, final @NotNull MetricsProfile profile,
                        final @NotNull ExportContent content) {
        this(run, profile, content, Acceptances.NONE);
    }

    /// @param run         for [ExportContent#SHOWN_ROWS], the run without the rows the tables hide
    /// @param profile     the profile the run was calculated with: its thresholds are written and rate the values
    /// @param acceptances the acceptances of the project, whose values the hot spots leave out
    public JsonExporter(final @NotNull MetricsRun run, final @NotNull MetricsProfile profile,
                        final @NotNull ExportContent content, final @NotNull Acceptances acceptances) {
        this(run, profile, content, acceptances, ChangeFrequency.NONE);
    }

    /// As above, with how often the hot spots change.
    ///
    /// @param frequency the commits that changed the files of the hot spots, written only when some were counted
    public JsonExporter(final @NotNull MetricsRun run, final @NotNull MetricsProfile profile,
                        final @NotNull ExportContent content, final @NotNull Acceptances acceptances,
                        final @NotNull ChangeFrequency frequency) {
        this.run = run;
        this.profile = profile;
        this.content = content;
        this.acceptances = acceptances;
        this.frequency = frequency;
    }

    @Override
    public void export(final PrintWriter writer) throws IOException {
        // Before anything is written, so that a missing profile name or time stamp fails with the file untouched
        final String profileName = Objects.requireNonNull(run.getProfileName());
        final String timestamp = Objects.requireNonNull(run.getTimestamp()).toIsoString();
        final HotSpotReport report = content == ExportContent.ALL || content == ExportContent.SUMMARY
                ? HotSpotFinder.find(run, null, profile, acceptances, false) : null;
        final JsonWriter json = new JsonWriter(writer);
        json.beginObject();
        json.name("format").beginObject(true)
                .name("name").value(FORMAT_NAME)
                .name("version").value(FORMAT_VERSION)
                .endObject();
        runMetadata(json, profileName, timestamp);
        metrics(json, report);
        if (content.hasTables()) {
            levels(json);
        }
        if (report != null) {
            summary(json, report);
        }
        json.endObject();
        writer.flush();
        Exporter.checkWritten(writer);
    }

    private void runMetadata(final JsonWriter json, final String profileName, final String timestamp) {
        json.name("run").beginObject();
        json.name("project").value(run.getProjectName());
        json.name("scope").value(run.getScopeName());
        json.name("profile").value(profileName);
        json.name("timestamp").value(timestamp);
        json.name("pluginVersion").value(PluginVersion.get());
        json.name("content").value(content.exportName());
        ids(json, "partialMetrics", run.getPartialMetrics());
        ids(json, "failedMetrics", run.getFailedMetrics());
        json.endObject();
    }

    private static void ids(final JsonWriter json, final @NonNls String name, final Collection<Metric> metrics) {
        json.name(name).beginArray(true);
        metrics.stream().map(Metric::getId).sorted().forEach(json::value);
        json.endArray();
    }

    // The metrics that have values, by level and then id, each with the thresholds of the profile. For only the Summary
    // those that have a crossing
    private void metrics(final JsonWriter json, final @Nullable HotSpotReport report) {
        final Set<Metric> listed = content == ExportContent.SUMMARY ? crossed(Objects.requireNonNull(report)) : null;
        json.name("metrics").beginArray();
        for (MetricLevel level : MetricLevel.values()) {
            final Metric[] metrics = run.getResults(level).getMetrics().clone();
            Arrays.sort(metrics, Comparator.comparing(Metric::getId));
            for (Metric metric : metrics) {
                if (listed == null || listed.contains(metric)) {
                    metric(json, metric);
                }
            }
        }
        json.endArray();
    }

    private static Set<Metric> crossed(final HotSpotReport report) {
        return report.hotSpots().stream().flatMap(hotSpot -> hotSpot.crossings().stream()).map(Crossing::metric)
                .collect(Collectors.toSet());
    }

    private void metric(final JsonWriter json, final Metric metric) {
        json.beginObject();
        json.name("id").value(metric.getId());
        json.name("level").value(metric.getLevel().exportName());
        json.name("abbreviation").value(metric.getAbbreviation());
        json.name("aggregation").value(lower(metric.getAggregation()));
        json.name("thresholds").beginArray();
        for (Limit limit : limitsOf(metric)) {
            json.beginObject(true)
                    .name("level").value(lower(limit.level()))
                    .name("side").value(lower(limit.side()))
                    .name("value").number(ExportNumbers.decimal(limit.value()))
                    .name("source").value(lower(limit.source()))
                    .endObject();
        }
        json.endArray();
        json.endObject();
    }

    // The effective thresholds of the metric in the profile; none for a metric the profile does not have
    private List<Limit> limitsOf(final Metric metric) {
        final MetricInstance instance = profile.getMetricInstance(metric);
        return instance == null ? List.of() : ThresholdResolver.effectiveLimits(instance);
    }

    private void levels(final JsonWriter json) {
        json.name("levels").beginArray();
        for (MetricLevel level : MetricLevel.values()) {
            final MetricsResult results = run.getResults(level);
            final Metric[] metrics = results.getMetrics().clone();
            if (metrics.length == 0) {
                continue;
            }
            Arrays.sort(metrics, Comparator.comparing(Metric::getId));
            final List<List<Limit>> limits = Arrays.stream(metrics).map(this::limitsOf).toList();
            json.beginObject();
            json.name("level").value(level.exportName());
            json.name("elements").beginArray();
            for (String measured : results.getMeasuredObjects()) {
                json.beginObject();
                json.name("name").value(measured);
                json.name("values").beginObject();
                for (int i = 0; i < metrics.length; i++) {
                    final Double value = results.getValueForMetric(metrics[i], measured);
                    if (value != null) {
                        json.name(metrics[i].getId());
                        measurement(json, metrics[i], value, ThresholdResolver.assess(limits.get(i), value));
                    }
                }
                json.endObject();
                json.endObject();
            }
            json.endArray();
            json.endObject();
        }
        json.endArray();
    }

    // {"value": 3, "severity": "ok"}; a value that is not a finite number is null, and `nonFinite` says which
    private static void measurement(final JsonWriter json, final Metric metric, final double value,
                                    final Assessment assessment) {
        json.beginObject(true);
        valueMembers(json, metric, value);
        json.name("severity").value(lower(assessment.severity()));
        json.endObject();
    }

    // The `value` member and, for a value that is not a finite number, the `nonFinite` one
    private static void valueMembers(final JsonWriter json, final Metric metric, final double value) {
        if (Double.isFinite(value)) {
            json.name("value").number(ExportNumbers.value(metric, value));
        } else {
            json.name("value").nullValue();
            json.name("nonFinite").value(Double.toString(value));
        }
    }

    private void summary(final JsonWriter json, final HotSpotReport report) {
        json.name("summary").beginObject();
        json.name("hasThresholds").value(report.hasThresholds());
        json.name("elementCount").value(report.elementCount());
        json.name("acceptedCount").value(report.acceptedCount());
        if (!frequency.isEmpty() && frequency.since() != null) {
            json.name("commitsSince").value(frequency.since().toString());
        }
        json.name("hotSpots").beginArray();
        for (HotSpot hotSpot : report.hotSpots()) {
            json.beginObject();
            json.name("level").value(hotSpot.level().exportName());
            json.name("element").value(hotSpot.element());
            json.name("severity").value(lower(hotSpot.severity()));
            final Integer commits = frequency.commitsOf(hotSpot);
            if (commits != null) {
                json.name("commits").value(commits);
            }
            if (!hotSpot.smells().isEmpty()) {
                json.name("smells").beginArray(true);
                hotSpot.smells().forEach(smell -> json.value(smell.smell().id()));
                json.endArray();
            }
            json.name("crossings").beginArray();
            for (Crossing crossing : hotSpot.crossings()) {
                json.beginObject(true);
                json.name("metric").value(crossing.metric().getId());
                valueMembers(json, crossing.metric(), crossing.value());
                json.name("severity").value(lower(crossing.severity()));
                json.name("side").value(lower(crossing.limit().side()));
                json.name("limit").number(ExportNumbers.decimal(crossing.limit().value()));
                final double excess = crossing.excess();
                if (Double.isFinite(excess)) {
                    json.name("excess").number(ExportNumbers.decimal(excess));
                } else {
                    json.name("excess").nullValue();
                }
                json.endObject();
            }
            json.endArray();
            json.endObject();
        }
        json.endArray();
        json.endObject();
    }

    // The name of an enum constant in lower case, as the JSON has it: `above`, `warning`, `reference`
    private static @NonNls String lower(final Enum<?> constant) {
        return constant.name().toLowerCase(Locale.ROOT);
    }
}
