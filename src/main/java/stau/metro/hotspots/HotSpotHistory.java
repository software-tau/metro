package stau.metro.hotspots;

import com.intellij.openapi.components.Service;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.LeftOut;
import stau.metro.run.MetricsRun;
import stau.metro.run.RunHistory;
import stau.metro.run.SnapshotFile;
import stau.metro.run.TimeStamp;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.ThresholdResolver;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/// Counts the hot spots of the runs of the history ([RunHistory]) as the Summary counts those of the run it shows, with
/// the same code ([HotSpotFinder]), the thresholds of the profile and the accepted values of now: a threshold changed
/// since, or a value accepted since, is not taken for a change of the code.
///
/// **What is compared.** Only the runs of the same scope and profile, measured in the same way (by the same version of
/// the plugin, with the same code excluded and the same measurement options, [LeftOut#between]), that have every metric
/// that the run shown is judged by. They are judged by those metrics alone: one that the run shown did not calculate, as
/// it is no longer in the profile, counts in none. The others are left out, and counted ([HotSpotTrend#leftOut]).
///
/// It reads whole snapshots, one at a time, so it is slow the first time, and remembers the counts of each file while
/// the thresholds and the acceptances are the same.
@Service(Service.Level.PROJECT)
public final class HotSpotHistory {

    /// The runs of a trend, the last ones: the history can keep hundreds, and each one is read whole
    static final int MAX_RUNS = 30;
    // As when a threshold is changed and changed back, or two tabs show the results of two profiles
    private static final int REMEMBERED_JUDGEMENTS = 4;

    private final RunHistory history;
    private final Map<Judgement, Map<RunFile, Counts>> remembered =
            Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Judgement, Map<RunFile, Counts>> eldest) {
                    return size() > REMEMBERED_JUDGEMENTS;
                }
            });

    public HotSpotHistory(@NotNull Project project) {
        this(RunHistory.getInstance(project));
    }

    private HotSpotHistory(@NotNull RunHistory history) {
        this.history = history;
    }

    public static @NotNull HotSpotHistory getInstance(@NotNull Project project) {
        return project.getService(HotSpotHistory.class);
    }

    /// For the tests, with the runs of another history.
    public static @NotNull HotSpotHistory of(@NotNull RunHistory history) {
        return new HotSpotHistory(history);
    }

    // A file of the history, which is written again when its run is passed to another profile
    private record RunFile(@NotNull Path path, @NotNull FileTime modified, long size) {
    }

    /// How the runs are judged.
    ///
    /// @param limits the thresholds of the metrics that judge them, by the id of the metric
    private record Judgement(@NotNull Map<String, List<Limit>> limits, @NotNull Acceptances acceptances,
                             boolean showAccepted) {

        boolean isBy(@NotNull Metric metric) {
            return limits.containsKey(metric.getId());
        }

        @NotNull Set<String> idsOf(@NotNull Collection<Metric> metrics) {
            return metrics.stream().filter(this::isBy).map(Metric::getId).collect(Collectors.toUnmodifiableSet());
        }
    }

    /// What is remembered of a run.
    ///
    /// @param measured the metrics of the judgement with values in it
    /// @param failed   those of them that failed
    /// @param partial  those of them that failed on some file
    private record Counts(int total, int errors, @NotNull Set<String> measured, @NotNull Set<String> failed,
                          @NotNull Set<String> partial) {
    }

    /// The hot spots of the last runs, up to the one shown. Off the EDT, as it reads the files of the history; it stops
    /// with a [com.intellij.openapi.progress.ProcessCanceledException] when its progress is cancelled.
    ///
    /// @param run         the run that the results show
    /// @param report      its hot spots, as the Summary shows them: with the accepted ones or without them
    /// @param profile     the profile whose thresholds judge the runs
    /// @param acceptances the acceptances of the project
    /// @return a trend without points for a run without a date, and for one of only the files that changed since a
    ///         reference: each of those measures other files
    public @NotNull HotSpotTrend trend(@NotNull MetricsRun run, @NotNull HotSpotReport report,
                                       @NotNull MetricsProfile profile, @NotNull Acceptances acceptances) {
        final TimeStamp timestamp = run.getTimestamp();
        if (timestamp == null || run.isPartial()) {
            return new HotSpotTrend(List.of(), Map.of());
        }
        final Judgement judgement = new Judgement(limitsOf(run, profile), acceptances, report.acceptedShown());
        final Set<String> measured = judgement.idsOf(run.getMetrics());
        final Set<String> partial = judgement.idsOf(run.getPartialMetrics());
        final Map<RunFile, Counts> known =
                remembered.computeIfAbsent(judgement, key -> Collections.synchronizedMap(new HashMap<>()));

        final Instant moment = RunHistory.momentOf(timestamp);
        final List<HotSpotTrend.Point> points = new ArrayList<>();
        points.add(new HotSpotTrend.Point(timestamp, true, report.hotSpots().size(), report.errorCount()));
        final Map<LeftOut, Integer> leftOut = new EnumMap<>(LeftOut.class);
        int read = 1;
        for (RunHistory.SavedRun saved : history.seriesOf(run).reversed()) {
            ProgressManager.checkCanceled();
            final RunHistory.Entry entry = saved.entry();
            if (entry.moment().equals(moment)) {
                continue;   // the run shown, whose hot spots are known
            }
            if (entry.moment().isAfter(moment)) {
                leftOut.merge(LeftOut.LATER, 1, Integer::sum);
                continue;
            }
            final LeftOut why = LeftOut.between(run, saved.header());
            if (why != null) {
                leftOut.merge(why, 1, Integer::sum);
                continue;
            }
            if (read == MAX_RUNS) {
                break;
            }
            read++;
            final Counts counts = countsOf(entry.file(), known, judgement, profile);
            if (counts == null) {
                leftOut.merge(LeftOut.UNREADABLE, 1, Integer::sum);
            } else if (!counts.measured().containsAll(measured) || !counts.failed().isEmpty()
                    || !counts.partial().equals(partial)) {
                leftOut.merge(LeftOut.OTHER_METRICS, 1, Integer::sum);
            } else {
                points.add(new HotSpotTrend.Point(saved.header().getTimestamp(), false, counts.total(), counts.errors()));
            }
        }
        return new HotSpotTrend(points.reversed(), leftOut);
    }

    // The thresholds of the metrics that judge the run shown: those with values in it, and those it calculated and that
    // found nothing to measure, which may have had something in an earlier run
    private static @NotNull Map<String, List<Limit>> limitsOf(@NotNull MetricsRun run,
                                                              @NotNull MetricsProfile profile) {
        final List<Metric> metrics = new ArrayList<>(run.getMetrics());
        final Set<Metric> calculated = run.getCalculatedMetrics();
        if (calculated != null) {
            calculated.stream().filter(metric -> !run.getFailedMetrics().contains(metric)).forEach(metrics::add);
        }
        final Map<String, List<Limit>> limits = new HashMap<>();
        for (Metric metric : metrics) {
            final List<Limit> ofMetric = ThresholdResolver.warningLimits(profile.getMetricInstance(metric));
            if (!ofMetric.isEmpty()) {
                limits.put(metric.getId(), List.copyOf(ofMetric));
            }
        }
        return Map.copyOf(limits);
    }

    /// @return null when the file cannot be read
    private static @Nullable Counts countsOf(@NotNull Path path, @NotNull Map<RunFile, Counts> known,
                                             @NotNull Judgement judgement, @NotNull MetricsProfile profile) {
        final RunFile file;
        try {
            final BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
            file = new RunFile(path, attributes.lastModifiedTime(), attributes.size());
        } catch (IOException e) {
            return null;
        }
        final Counts before = known.get(file);
        if (before != null) {
            return before;
        }
        final MetricsRun run = SnapshotFile.read(path.toFile()).run();
        if (run == null) {
            return null;
        }
        final Counts counts = judge(run, judgement, profile);
        known.keySet().removeIf(other -> other.path().equals(path));
        known.put(file, counts);
        return counts;
    }

    private static @NotNull Counts judge(@NotNull MetricsRun run, @NotNull Judgement judgement,
                                         @NotNull MetricsProfile profile) {
        final MetricsRun judged = run.withMetrics(judgement::isBy);
        final HotSpotReport report = HotSpotFinder.find(judged, null, profile,
                judgement.acceptances().withKeysOf(judged, profile), judgement.showAccepted());
        return new Counts(report.hotSpots().size(), report.errorCount(), judgement.idsOf(judged.getMetrics()),
                judgement.idsOf(judged.getFailedMetrics()), judgement.idsOf(judged.getPartialMetrics()));
    }
}
