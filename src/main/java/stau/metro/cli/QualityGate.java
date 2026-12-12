package stau.metro.cli;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.export.MarkdownSummaryExporter;
import stau.metro.hotspots.Crossing;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MeasuredFiles;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.ThresholdResolver;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/// Judges the values of a run against the thresholds of its profile for the headless command, and gives its exit
/// code. A value is judged with the same rule as the icons of the results table and the Summary
/// ([ThresholdResolver#warningLimits]); a value fails when it is beyond an error threshold or, when warnings fail too,
/// beyond a warning threshold.
///
/// **Without a baseline**, every such value fails, and the run fails with [ExitCode#THRESHOLD_EXCEEDED].
///
/// **With a baseline** (a snapshot), the values that were already that far in it are accepted: a value fails only if
/// it is beyond a higher threshold than its element was in the baseline, so from within the thresholds or from a
/// warning to an error, or (when warnings fail) from within the thresholds to a warning. The run then fails with
/// [ExitCode#WORSE_THAN_BASELINE]. Both runs are judged with the thresholds of this profile; an element is matched by
/// its level and key, so a renamed or moved one is new. A metric with no value in the baseline (added since, or failed
/// there) is not compared, as the Summary does not compare it, and none of its values fails.
///
/// **A partial run** (`--changed-since`, the files changed since a reference) judges only the methods, classes and
/// interfaces: the values of packages, modules, file types and the project cover only the changed files
/// ([MetricLevel#isAggregate]), so a threshold on them says nothing about the element and none of them fails. Nor
/// does one of a run compared with a baseline of changed files ([MetricsRun#isPartial]), whose values of them are
/// those of some files.
///
/// **A baseline of changed files** has no value of the elements of the other files, which it did not measure, though
/// they may have been there: an element that it does not have is new only if it measured its file ([MeasuredFiles]),
/// as a method added to a class it measured. One of a file it did not measure is not compared with it: it is judged as
/// without a baseline, by the thresholds alone, so that the gate is as strict with it as with new code, and it fails
/// as a value beyond the thresholds ([ExitCode#THRESHOLD_EXCEEDED]), not as one worse than the baseline. The run
/// fails with [ExitCode#WORSE_THAN_BASELINE] if any value that fails was compared with the baseline.
///
/// **Acceptances.** A value covered by an acceptance of the project ([Acceptances#covers], the file
/// `.idea/stau-metro-baseline.xml`) does not fail, with or without a baseline snapshot, and is counted as accepted; a
/// value worse than accepted is judged as any other.
public final class QualityGate {

    // worst first: severity, excess, then by level, element and metric for a stable order
    private static final Comparator<Failure> WORST_FIRST =
            Comparator.comparing((Failure failure) -> failure.crossing().severity()).reversed()
                    .thenComparing(Comparator.comparingDouble((Failure failure) -> failure.crossing().excess())
                            .reversed())
                    .thenComparing(Failure::level)
                    .thenComparing(Failure::element, StringUtil::naturalCompare)
                    .thenComparing(failure -> failure.crossing().metric().getId());

    private QualityGate() {
    }

    /// A value that fails.
    ///
    /// @param level    the level of the element
    /// @param element  the key of the element in the run
    /// @param crossing the value and the threshold it is beyond
    /// @param baseline how the value of the element compared with the thresholds in the baseline: [Severity#NONE] when
    ///                 the baseline has no value for it, or when there is no baseline
    /// @param compared whether the value was judged against the baseline: `false` without one, and for an element of a
    ///                 file that a baseline of changed files did not measure, judged by the thresholds alone
    public record Failure(@NotNull MetricLevel level, @NotNull String element, @NotNull Crossing crossing,
                          @NotNull Severity baseline, boolean compared)
            implements MarkdownSummaryExporter.FailingValue {
    }

    /// The outcome.
    ///
    /// @param failures    the values that fail, worst first
    /// @param notCompared the metrics with thresholds that the baseline has no value of, so they were not judged; empty
    ///                    without a baseline
    /// @param exitCode    [ExitCode#OK] when nothing fails
    /// @param accepted    the values that would fail and do not because an acceptance covers them
    public record Verdict(@NotNull List<Failure> failures, @NotNull Set<Metric> notCompared,
                          @NotNull ExitCode exitCode, int accepted) {

        public Verdict {
            failures = List.copyOf(failures);
            notCompared = Set.copyOf(notCompared);
        }
    }

    /// @param run            the run to judge
    /// @param baseline       the snapshot to compare with, or `null` to judge the run alone
    /// @param profile        the profile whose thresholds judge both runs
    /// @param failOnWarnings whether a value beyond a warning threshold fails, not only one beyond an error threshold
    public static @NotNull Verdict judge(@NotNull MetricsRun run, @Nullable MetricsRun baseline,
                                         @NotNull MetricsProfile profile, boolean failOnWarnings) {
        return judge(run, baseline, profile, failOnWarnings, Acceptances.NONE);
    }

    /// @param acceptances the acceptances of the project: a value they cover does not fail
    public static @NotNull Verdict judge(@NotNull MetricsRun run, @Nullable MetricsRun baseline,
                                         @NotNull MetricsProfile profile, boolean failOnWarnings,
                                         @NotNull Acceptances acceptances) {
        return judge(run, baseline, profile, failOnWarnings, acceptances, false);
    }

    /// @param partial whether the run measured only some of the files of its scope: the levels that sum up files are
    ///                then not judged, nor when the baseline did
    public static @NotNull Verdict judge(@NotNull MetricsRun run, @Nullable MetricsRun baseline,
                                         @NotNull MetricsProfile profile, boolean failOnWarnings,
                                         @NotNull Acceptances acceptances, boolean partial) {
        int accepted = 0;
        final Severity failing = failOnWarnings ? Severity.WARNING : Severity.ERROR;
        final List<Failure> failures = new ArrayList<>();
        final Set<Metric> notCompared = new LinkedHashSet<>();
        final boolean noAggregates = partial || baseline != null && baseline.isPartial();
        // the files of the elements of the run that a baseline of changed files measured
        final MeasuredFiles filesBefore =
                baseline != null && baseline.isPartial() ? new MeasuredFiles(baseline, run) : null;
        for (MetricLevel level : MetricLevel.values()) {
            if (noAggregates && level.isAggregate()) {
                continue;
            }
            final MetricsResult results = run.getResults(level);
            final MetricsResult before = baseline == null ? null : baseline.getResults(level);
            final Set<Metric> measuredBefore = before == null ? Set.of() : Set.of(before.getMetrics());
            for (Metric metric : results.getMetrics()) {
                final List<Limit> limits = ThresholdResolver.warningLimits(profile.getMetricInstance(metric));
                if (limits.isEmpty()) {
                    continue;
                }
                if (before != null && !measuredBefore.contains(metric)) {
                    notCompared.add(metric);
                    continue;
                }
                for (String element : results.getMeasuredObjects()) {
                    final Double value = results.getValueForMetric(metric, element);
                    final Assessment now = ThresholdResolver.assess(limits, value);
                    if (now.severity().compareTo(failing) < 0) {
                        continue;
                    }
                    final boolean compared = before != null
                            && (filesBefore == null || filesBefore.measuredFileOf(level, element));
                    final Severity then = !compared ? Severity.NONE
                            : ThresholdResolver.assess(limits, before.getValueForMetric(metric, element)).severity();
                    if (compared && now.severity().compareTo(then) <= 0) {
                        continue;
                    }
                    final Limit crossed = Objects.requireNonNull(now.crossed());
                    final double v = Objects.requireNonNull(value);
                    if (acceptances.covers(metric, element, v, crossed)) {
                        accepted++;
                        continue;
                    }
                    failures.add(new Failure(level, element,
                            new Crossing(metric, v, crossed, now.severity(), Crossing.excess(v, crossed)), then,
                            compared));
                }
            }
        }
        failures.sort(WORST_FIRST);
        final ExitCode exitCode = failures.isEmpty() ? ExitCode.OK
                : failures.stream().anyMatch(Failure::compared) ? ExitCode.WORSE_THAN_BASELINE
                : ExitCode.THRESHOLD_EXCEEDED;
        return new Verdict(failures, notCompared, exitCode, accepted);
    }
}
