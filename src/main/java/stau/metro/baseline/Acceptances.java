package stau.metro.baseline;

import com.intellij.openapi.progress.ProgressManager;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.scope.ScopeKey;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.ThresholdResolver;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/// The acceptances of a project, by metric and element; immutable, so any thread can read it.
///
/// **The rule.** A value beyond a threshold ([ThresholdResolver#assess], the one warning rule) is covered by the
/// acceptance of its metric and element when it is not beyond the accepted value in the direction of the threshold it
/// crosses ([#covers]): not above it for an "above" threshold, not below it for a "below" one. An equal or a better
/// value stays covered; a worse one is a hot spot again.
///
/// The element is matched by its key as it is, so a renamed or moved element, or one whose key gets qualified because
/// another module now has an element of that name, no longer matches its acceptance. Such acceptances stay until a
/// run of the whole project removes them ([#missingIn]).
public final class Acceptances {

    /// No acceptance: every value beyond a threshold counts.
    public static final Acceptances NONE = new Acceptances(Map.of());

    // The order of the file: by element, then by metric, as plain strings, whatever the locale
    static final Comparator<Acceptance> ORDER = Comparator.comparing(Acceptance::element)
            .thenComparing(Acceptance::metricId);

    private final Map<Acceptance.Key, Acceptance> byKey;

    private Acceptances(@NotNull Map<Acceptance.Key, Acceptance> byKey) {
        this.byKey = byKey;
    }

    /// @return the acceptances given; of two with the same key, the last one
    public static @NotNull Acceptances of(@NotNull Collection<Acceptance> acceptances) {
        if (acceptances.isEmpty()) {
            return NONE;
        }
        final Map<Acceptance.Key, Acceptance> map = new HashMap<>();
        for (Acceptance acceptance : acceptances) {
            map.put(acceptance.key(), acceptance);
        }
        return new Acceptances(Map.copyOf(map));
    }

    public boolean isEmpty() {
        return byKey.isEmpty();
    }

    public int size() {
        return byKey.size();
    }

    /// @return every acceptance, by element and then by metric id
    public @NotNull List<Acceptance> all() {
        return byKey.values().stream().sorted(ORDER).toList();
    }

    public @Nullable Acceptance get(@NotNull Acceptance.Key key) {
        return byKey.get(key);
    }

    public @Nullable Acceptance get(@NotNull Metric metric, @NotNull String element) {
        return byKey.isEmpty() ? null : byKey.get(Acceptance.Key.of(metric, element));
    }

    /// Whether the value of the metric for the element, beyond the limit it crosses, is covered by an acceptance.
    public boolean covers(@NotNull Metric metric, @NotNull String element, double value, @NotNull Limit crossed) {
        final Acceptance acceptance = get(metric, element);
        return acceptance != null && covers(acceptance, value, crossed);
    }

    /// Whether the acceptance covers a value beyond the limit it crosses: the value is not beyond the accepted one in
    /// the direction of the limit.
    public static boolean covers(@NotNull Acceptance acceptance, double value, @NotNull Limit crossed) {
        return !Double.isNaN(value) && !crossed.side().isCrossedBy(value, acceptance.value());
    }

    /// @return these acceptances with the ones given, which replace those of the same key
    public @NotNull Acceptances with(@NotNull Collection<Acceptance> added) {
        if (added.isEmpty()) {
            return this;
        }
        final Map<Acceptance.Key, Acceptance> map = new HashMap<>(byKey);
        for (Acceptance acceptance : added) {
            map.put(acceptance.key(), acceptance);
        }
        return new Acceptances(Map.copyOf(map));
    }

    /// @return these acceptances without the ones of the keys given
    public @NotNull Acceptances without(@NotNull Collection<Acceptance.Key> removed) {
        final Map<Acceptance.Key, Acceptance> map = new HashMap<>(byKey);
        removed.forEach(map::remove);
        return map.size() == byKey.size() ? this : map.isEmpty() ? NONE : new Acceptances(Map.copyOf(map));
    }

    /// What creating a baseline from a run gives.
    ///
    /// @param acceptances the acceptances after it
    /// @param accepted    the values of the run beyond a threshold, all of them accepted now
    public record Baseline(@NotNull Acceptances acceptances, int accepted) {
    }

    /// The acceptances with a baseline taken from a run: every value of the run beyond a threshold of the profile is
    /// accepted at that value, keeping the reason of an acceptance it had; the acceptances of the elements the run
    /// measured with a metric of thresholds, and that are within them now, are removed. The acceptances of the
    /// elements and metrics the run did not measure stay.
    public @NotNull Baseline withBaselineOf(@NotNull MetricsRun run, @NotNull MetricsProfile profile) {
        final Map<Acceptance.Key, Acceptance> map = new HashMap<>(byKey);
        int accepted = 0;
        for (MetricLevel level : MetricLevel.values()) {
            final MetricsResult results = run.getResults(level);
            final String[] elements = results.getMeasuredObjects();
            for (Metric metric : results.getMetrics()) {
                final List<Limit> limits = ThresholdResolver.warningLimits(profile.getMetricInstance(metric));
                if (limits.isEmpty()) {
                    continue;
                }
                ProgressManager.checkCanceled();
                for (String element : elements) {
                    final Double value = results.getValueForMetric(metric, element);
                    if (value == null) {
                        continue;
                    }
                    final Acceptance.Key key = Acceptance.Key.of(metric, element);
                    final Assessment assessment = ThresholdResolver.assess(limits, value);
                    if (assessment.severity().isProblem()) {
                        final Acceptance before = map.get(key);
                        map.put(key, new Acceptance(metric, element, value, before == null ? null : before.reason()));
                        accepted++;
                    } else {
                        map.remove(key);
                    }
                }
            }
        }
        return new Baseline(map.isEmpty() ? NONE : new Acceptances(Map.copyOf(map)), accepted);
    }

    /// Why a run cannot tell which acceptances are of elements that no longer exist ([#missingIn]).
    public enum Undecidable {
        /// A run of changed files, of a module, of a directory, of any other scope or without the test sources: it does
        /// not measure elements that still exist.
        PART_OF_THE_PROJECT,
        /// A snapshot or a run read from the history, which does not know the metrics it calculated.
        METRICS_NOT_KNOWN,
        /// A run that measured no source file, or does not know how many.
        NO_SOURCE_FILES,
        /// The project has files of a language the run could not measure ([MetricsRun#hasUnmeasuredLanguage]).
        UNMEASURED_LANGUAGE,
        /// The project had unloaded modules ([MetricsRun#hasUnloadedModules]).
        UNLOADED_MODULES,
        /// The measurement settings the project shares were not read exactly
        /// ([MetricsRun.SettingsSource#SHARED_INEXACT]).
        INEXACT_SETTINGS;

        /// The reason, as the IDE and the CI command say it.
        public @NotNull @Nls String text() {
            return switch (this) {
                case PART_OF_THE_PROJECT -> MetroBundle.message("baseline.undecidable.part");
                case METRICS_NOT_KNOWN -> MetroBundle.message("baseline.undecidable.metrics-not-known");
                case NO_SOURCE_FILES -> MetroBundle.message("baseline.undecidable.no-source-files");
                case UNMEASURED_LANGUAGE -> MetroBundle.message("baseline.undecidable.unmeasured-language");
                case UNLOADED_MODULES -> MetroBundle.message("baseline.undecidable.unloaded-modules");
                case INEXACT_SETTINGS -> MetroBundle.message("baseline.undecidable.inexact-settings");
            };
        }
    }

    /// Why the run cannot tell which acceptances are of elements that no longer exist, the first reason in the order of
    /// [Undecidable]; `null` when it can: a run of the whole project with its test sources, which knows the metrics it
    /// calculated and measured some source file, in a project where every file of a language the plugin measures could
    /// be measured, without unloaded modules, and with measurement settings read exactly.
    public static @Nullable Undecidable undecidable(@NotNull MetricsRun run) {
        if (run.isPartial() || !ScopeKey.isWholeProject(run.getScopeKey())) {
            return Undecidable.PART_OF_THE_PROJECT;
        }
        if (run.getCalculatedMetrics() == null) {
            return Undecidable.METRICS_NOT_KNOWN;
        }
        if (run.getSourceFiles() <= 0) {
            return Undecidable.NO_SOURCE_FILES;
        }
        if (run.hasUnmeasuredLanguage()) {
            return Undecidable.UNMEASURED_LANGUAGE;
        }
        if (run.hasUnloadedModules()) {
            return Undecidable.UNLOADED_MODULES;
        }
        return run.getSettingsSource() == MetricsRun.SettingsSource.SHARED_INEXACT ? Undecidable.INEXACT_SETTINGS
                : null;
    }

    /// Whether the run can tell which acceptances are of elements that no longer exist: [#undecidable] has no reason.
    public static boolean findsMissingElements(@NotNull MetricsRun run) {
        return undecidable(run) == null;
    }

    /// The acceptances of elements that a run of the whole project ([#findsMissingElements]) no longer finds, by
    /// element and then by metric id; none for any other run. An acceptance is of a missing element when the run
    /// calculated its metric and no metric of the level of that metric measured the element: a key that no row of the
    /// level has, such as that of a class renamed, moved or deleted, or of a method whose signature changed.
    ///
    /// An acceptance stays, being possibly of an element that still exists, when:
    ///
    /// - its metric was not calculated by the run (not in its profile, or unknown to this version);
    /// - a metric of its level failed or is partial in the run: the elements of a file it failed on may be missing
    ///   from the level;
    /// - no element at all was measured in its level.
    ///
    /// The run decides what is measured, so an element that its measurement settings leave out (generated code, the
    /// scripts, the Kotlin of other platforms) counts as missing: the CI command prunes only with settings the project
    /// shares, and the IDE says so when they are not.
    public @NotNull List<Acceptance> missingIn(@NotNull MetricsRun run) {
        if (byKey.isEmpty() || !findsMissingElements(run)) {
            return List.of();
        }
        final Map<String, Metric> calculated = new HashMap<>();
        for (Metric metric : Objects.requireNonNull(run.getCalculatedMetrics())) {
            calculated.put(metric.getId(), metric);
        }
        final Set<MetricLevel> incomplete = EnumSet.noneOf(MetricLevel.class);
        run.getPartialMetrics().forEach(metric -> incomplete.add(metric.getLevel()));
        run.getFailedMetrics().forEach(metric -> incomplete.add(metric.getLevel()));
        final Map<MetricLevel, Set<String>> measured = new EnumMap<>(MetricLevel.class);
        final List<Acceptance> missing = new ArrayList<>();
        for (Acceptance acceptance : byKey.values()) {
            final Metric metric = calculated.get(acceptance.metricId());
            if (metric == null || incomplete.contains(metric.getLevel())) {
                continue;
            }
            final Set<String> elements = measured.computeIfAbsent(metric.getLevel(),
                    level -> Set.of(run.getResults(level).getMeasuredObjects()));
            if (!elements.isEmpty() && !elements.contains(acceptance.element())) {
                missing.add(acceptance);
            }
        }
        missing.sort(ORDER);
        return missing;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Acceptances acceptances && byKey.equals(acceptances.byKey);
    }

    @Override
    public int hashCode() {
        return byKey.hashCode();
    }

    @Override
    public String toString() {
        return "Acceptances" + all();
    }
}
