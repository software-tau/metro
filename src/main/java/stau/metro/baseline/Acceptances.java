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
import stau.metro.run.PluginVersion;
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
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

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
///
/// The keys that count are those of a run of the whole project. A run of a part of it may give an element another one,
/// as it does not know that a module it did not measure has an element of that name: whoever judges or shows its values
/// reads the acceptances with its keys ([#withKeysOf]), and a baseline taken from it is written with those of the
/// project ([#withBaselineOf(MetricsRun, MetricsProfile, Map)]).
///
/// They know the version of the plugin that last took a baseline from a run ([#getPluginVersion]): another one may give
/// other values to the same code ([#isOfOtherVersion]).
public final class Acceptances {

    /// No acceptance: every value beyond a threshold counts.
    public static final Acceptances NONE = new Acceptances(Map.of(), null);

    // The order of the file: by element, then by metric, as plain strings, whatever the locale
    static final Comparator<Acceptance> ORDER = Comparator.comparing(Acceptance::element)
            .thenComparing(Acceptance::metricId);

    private final Map<Acceptance.Key, Acceptance> byKey;
    private final @Nullable String pluginVersion;

    private Acceptances(@NotNull Map<Acceptance.Key, Acceptance> byKey, @Nullable String pluginVersion) {
        this.byKey = byKey;
        this.pluginVersion = pluginVersion;
    }

    // None has no version
    private static @NotNull Acceptances of(@NotNull Map<Acceptance.Key, Acceptance> map,
                                           @Nullable String pluginVersion) {
        return map.isEmpty() ? NONE : new Acceptances(Map.copyOf(map), pluginVersion);
    }

    /// @return the acceptances given, of the version that is running; of two with the same key, the last one
    public static @NotNull Acceptances of(@NotNull Collection<Acceptance> acceptances) {
        return of(acceptances, PluginVersion.get());
    }

    /// @param pluginVersion the version of [#getPluginVersion]
    /// @return the acceptances given; of two with the same key, the last one
    public static @NotNull Acceptances of(@NotNull Collection<Acceptance> acceptances,
                                          @Nullable String pluginVersion) {
        if (acceptances.isEmpty()) {
            return NONE;
        }
        final Map<Acceptance.Key, Acceptance> map = new HashMap<>();
        for (Acceptance acceptance : acceptances) {
            map.put(acceptance.key(), acceptance);
        }
        return of(map, pluginVersion);
    }

    /// The version of the plugin whose values the acceptances are: that of the last baseline taken from a run
    /// ([#withBaselineOf]) or, without one, that of the first value accepted. Accepting some values or removing them
    /// does not change it, as the others stay as they were. `null` when it is not known: there are none, or their file
    /// is from before it had the version.
    public @Nullable String getPluginVersion() {
        return pluginVersion;
    }

    /// Whether there are acceptances and another version of the plugin than the one that is running took them, so that
    /// the same code may have other values now: a value beyond a threshold may be new, or worse than the accepted one,
    /// only for that.
    public boolean isOfOtherVersion() {
        return !isEmpty() && PluginVersion.isOther(pluginVersion);
    }

    /// The version of the acceptances as the texts name it: "Stau Metro 0.1.6", or "an earlier version of Stau Metro"
    /// when it is not known, as only the versions before it was written leave it out.
    public @NotNull @Nls String versionText() {
        return pluginVersion == null ? MetroBundle.message("baseline.version.earlier")
                : MetroBundle.message("baseline.version", pluginVersion);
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

    /// @return these acceptances with the ones given, which replace those of the same key; when there were none, of the
    ///         version that is running
    public @NotNull Acceptances with(@NotNull Collection<Acceptance> added) {
        if (added.isEmpty()) {
            return this;
        }
        final Map<Acceptance.Key, Acceptance> map = new HashMap<>(byKey);
        for (Acceptance acceptance : added) {
            map.put(acceptance.key(), acceptance);
        }
        return of(map, isEmpty() ? PluginVersion.get() : pluginVersion);
    }

    /// @return these acceptances without the ones of the keys given
    public @NotNull Acceptances without(@NotNull Collection<Acceptance.Key> removed) {
        final Map<Acceptance.Key, Acceptance> map = new HashMap<>(byKey);
        removed.forEach(map::remove);
        return map.size() == byKey.size() ? this : of(map, pluginVersion);
    }

    /// The acceptance of a metric for an element that can have any of the keys ([MetricsRun#possibleKeys]), as the
    /// editor finds the one of an element of its file: one that covers the value, or else the one of the first key that
    /// has one; `null` when none has.
    ///
    /// @param value   the value of the element, or `null` if it has none
    /// @param crossed the limit the value is beyond, or `null` if it is within the thresholds
    public @Nullable Acceptance find(@NotNull Metric metric, @NotNull List<String> keys, @Nullable Double value,
                                     @Nullable Limit crossed) {
        Acceptance found = null;
        for (String key : keys) {
            final Acceptance acceptance = get(metric, key);
            if (acceptance != null) {
                if (value != null && crossed != null && covers(acceptance, value, crossed)) {
                    return acceptance;
                }
                found = found == null ? acceptance : found;
            }
        }
        return found;
    }

    /// These acceptances as the rows of the run have them, to judge or show its values: those of a run of part of the
    /// project that are accepted under another key of their element ([MetricsRun#possibleKeys]), as the class of a name
    /// that a module it did not measure has too, are also under the one it has in the run. When several are of the
    /// element, the one that covers its value counts. Only to be read: what the project keeps is never written from it.
    ///
    /// @param profile the profile whose thresholds judge the values
    /// @return these same acceptances for a run of the whole project, whose keys are theirs
    public @NotNull Acceptances withKeysOf(@NotNull MetricsRun run, @NotNull MetricsProfile profile) {
        if (byKey.isEmpty() || run.hasKeysOfProject()) {
            return this;
        }
        final Set<String> accepted = new HashSet<>();
        byKey.keySet().forEach(key -> accepted.add(key.element()));
        final List<Acceptance> found = new ArrayList<>();
        for (MetricLevel level : MetricLevel.values()) {
            final MetricsResult results = run.getResults(level);
            for (String element : results.getMeasuredObjects()) {
                final List<String> keys = results.possibleKeys(element);
                if (keys.stream().skip(1).noneMatch(accepted::contains)) {
                    continue;
                }
                ProgressManager.checkCanceled();
                for (Metric metric : results.getMetrics()) {
                    final Double value = results.getValueForMetric(metric, element);
                    final Limit crossed = ThresholdResolver.assess(
                            ThresholdResolver.warningLimits(profile.getMetricInstance(metric)), value).crossed();
                    final Acceptance acceptance = find(metric, keys, value, crossed);
                    if (acceptance != null && !acceptance.element().equals(element)) {
                        found.add(new Acceptance(metric, element, acceptance.value(), acceptance.reason()));
                    }
                }
            }
        }
        return with(found);
    }

    /// These acceptances as the rows of the run have them, for a gate, which must not let a value pass for an
    /// acceptance that a run of the whole project does not find: the one of each value beyond a threshold is that
    /// under the key the project gives its element, and no other. The one that [#withKeysOf] finds may be of the
    /// element of another module, or left from before another module had the name or from when one did.
    ///
    /// @param projectKeys gives the keys in the whole project of some rows of the run, by level, as
    ///                    [stau.metro.run.ProjectRowKeys#ofRows]; asked once, for the rows beyond a threshold with
    ///                    something accepted under a key that their element can have
    /// @return these same acceptances for a run of the whole project, whose keys are theirs
    public @NotNull Acceptances withProjectKeysOf(
            @NotNull MetricsRun run, @NotNull MetricsProfile profile,
            @NotNull Function<Map<MetricLevel, Set<String>>, Map<MetricLevel, Map<String, String>>> projectKeys) {
        if (byKey.isEmpty() || run.hasKeysOfProject()) {
            return this;
        }
        final Set<String> accepted = new HashSet<>();
        byKey.keySet().forEach(key -> accepted.add(key.element()));
        final Map<MetricLevel, Set<String>> rows = new EnumMap<>(MetricLevel.class);
        beyondThresholds(run, profile).forEach((level, elements) -> {
            final Set<String> ofLevel = elements.stream()
                    .filter(element -> run.possibleKeys(level, element).stream().anyMatch(accepted::contains))
                    .collect(Collectors.toSet());
            if (!ofLevel.isEmpty()) {
                rows.put(level, ofLevel);
            }
        });
        if (rows.isEmpty()) {
            return this;
        }
        final List<Acceptance> found = new ArrayList<>();
        final List<Acceptance.Key> ofOthers = new ArrayList<>();
        projectKeys.apply(rows).forEach((level, keys) -> keys.forEach((element, key) -> {
            for (Metric metric : run.getResults(level).getMetrics()) {
                ofOthers.add(Acceptance.Key.of(metric, element));
                final Acceptance acceptance = get(metric, key);
                if (acceptance != null) {
                    found.add(new Acceptance(metric, element, acceptance.value(), acceptance.reason()));
                }
            }
        }));
        // of the same version, also when they are all of the elements of others
        return of(without(ofOthers).with(found).byKey, pluginVersion);
    }

    /// What creating a baseline from a run gives.
    ///
    /// @param acceptances the acceptances after it
    /// @param accepted    the values of the run beyond a threshold, all of them accepted now
    /// @param changed     those of them that were not accepted before, or were at another value
    /// @param worsened    those of them that were accepted at a value that no longer covered them: hot spots that stop
    ///                    being so
    /// @param removed     the values that were accepted and are within the thresholds now, no longer accepted
    public record Baseline(@NotNull Acceptances acceptances, int accepted, int changed, int worsened, int removed) {
    }

    /// The acceptances with a baseline taken from a run: every value of the run beyond a threshold of the profile is
    /// accepted at that value, keeping the reason of an acceptance it had; the acceptances of the elements the run
    /// measured with a metric of thresholds, and that are within them now, are removed. The acceptances of the
    /// elements and metrics the run did not measure stay. So do those of the packages, modules, file types and project
    /// in a run of part of the project, whose values cover that part only, unless the value of the part is already worse
    /// than the accepted one. When some value is accepted, the acceptances are from then on of the version that measured
    /// the run ([#getPluginVersion]), also those that stay: nothing else would bring them up to date.
    public @NotNull Baseline withBaselineOf(@NotNull MetricsRun run, @NotNull MetricsProfile profile) {
        return withBaselineOf(run, profile, Map.of());
    }

    /// The acceptances with a baseline taken from a run, as [#withBaselineOf(MetricsRun, MetricsProfile)] says, that
    /// writes the values of a run of part of the project under the keys that a run of the whole project gives their
    /// elements. The acceptances an element had under another of its keys ([MetricsRun#possibleKeys]) are replaced or
    /// removed with it, as they would go on covering the value they had in the next run of that part.
    ///
    /// @param projectKeys by level, the key in the whole project of each element beyond a threshold
    ///                    ([#beyondThresholds]) that has another one in the run
    public @NotNull Baseline withBaselineOf(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                                            @NotNull Map<MetricLevel, Map<String, String>> projectKeys) {
        final Map<Acceptance.Key, Acceptance> map = new HashMap<>(byKey);
        final boolean keysOfProject = run.hasKeysOfProject();
        int accepted = 0;
        int changed = 0;
        int worsened = 0;
        int removed = 0;
        for (MetricLevel level : MetricLevel.values()) {
            final MetricsResult results = run.getResults(level);
            final String[] elements = results.getMeasuredObjects();
            final Map<String, String> ofLevel = projectKeys.getOrDefault(level, Map.of());
            // what the part of an element says cannot lower or remove what is accepted of all of it
            final boolean ofPart = level.isAggregate() && !keysOfProject;
            // the same for every metric of the element
            final Map<String, List<String>> possible = new HashMap<>();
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
                    final Assessment assessment = ThresholdResolver.assess(limits, value);
                    final List<String> keys = keysOfProject ? List.of(element)
                            : possible.computeIfAbsent(element, results::possibleKeys);
                    final Acceptance before = find(metric, keys, value, assessment.crossed());
                    if (ofPart && before != null
                            && (assessment.crossed() == null || covers(before, value, assessment.crossed()))) {
                        if (assessment.severity().isProblem()) {
                            accepted++;
                        }
                        continue;
                    }
                    if (before != null) {
                        keys.forEach(key -> map.remove(Acceptance.Key.of(metric, key)));
                    }
                    if (assessment.severity().isProblem()) {
                        final String key = ofLevel.getOrDefault(element, element);
                        map.put(Acceptance.Key.of(metric, key),
                                new Acceptance(metric, key, value, before == null ? null : before.reason()));
                        accepted++;
                        if (before == null || before.value() != value) {
                            changed++;
                        }
                        if (before != null && !covers(before, value, Objects.requireNonNull(assessment.crossed()))) {
                            worsened++;
                        }
                    } else if (before != null) {
                        removed++;
                    }
                }
            }
        }
        return new Baseline(of(map, accepted > 0 ? run.getPluginVersion() : pluginVersion), accepted, changed, worsened,
                removed);
    }

    /// These acceptances without a change made to them: each one that it added, replaced or removed is again as it was
    /// before, but for those that changed again since, which stay as they are. So is their version, if the change gave
    /// them another one.
    ///
    /// @param before the acceptances before the change
    /// @param after  those that the change left
    /// @return the ones before the change when nothing else changed since
    public @NotNull Acceptances undoing(@NotNull Acceptances before, @NotNull Acceptances after) {
        final Map<Acceptance.Key, Acceptance> map = new HashMap<>(byKey);
        final Set<Acceptance.Key> keys = new HashSet<>(before.byKey.keySet());
        keys.addAll(after.byKey.keySet());
        for (Acceptance.Key key : keys) {
            final Acceptance was = before.get(key);
            final Acceptance left = after.get(key);
            if (Objects.equals(was, left) || !Objects.equals(get(key), left)) {
                continue;
            }
            if (was == null) {
                map.remove(key);
            } else {
                map.put(key, was);
            }
        }
        // what is left of a change to no acceptances was accepted since then, and keeps its version
        return of(map, before.isEmpty() || !Objects.equals(pluginVersion, after.pluginVersion) ? pluginVersion
                : before.pluginVersion);
    }

    /// The elements of the run with some value beyond a threshold of the profile, which a baseline taken from it
    /// accepts, by level.
    public static @NotNull Map<MetricLevel, Set<String>> beyondThresholds(@NotNull MetricsRun run,
                                                                          @NotNull MetricsProfile profile) {
        final Map<MetricLevel, Set<String>> beyond = new EnumMap<>(MetricLevel.class);
        for (MetricLevel level : MetricLevel.values()) {
            final MetricsResult results = run.getResults(level).filterRowsWithoutWarnings(profile);
            beyond.put(level, new LinkedHashSet<>(List.of(results.getMeasuredObjects())));
        }
        return beyond;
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
    /// shares, and the IDE says so when they are not. So does an element of the code that the project excludes from the
    /// metrics ([MetricsRun#getExcludedCode]), which both say.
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
        return other instanceof Acceptances acceptances && byKey.equals(acceptances.byKey)
                && Objects.equals(pluginVersion, acceptances.pluginVersion);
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
