package stau.metro.hotspots;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.run.MeasuredFiles;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.ThresholdResolver;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Finds the elements beyond a threshold in a metrics run, with the same rule and profile as the icons of the results
 * table, and compares them with a snapshot. The values covered by an acceptance of the project are left out, or
 * marked, as the caller asks. Each one says the design smells of its element ({@link DesignSmell}), which do not make a
 * hot spot of an element that is within its thresholds.
 */
public final class HotSpotFinder {

    private static final Comparator<Crossing> CROSSING_ORDER = Crossing.WORST_FIRST
            .thenComparing(crossing -> crossing.metric().getId());
    private static final Comparator<HotSpot> HOT_SPOT_ORDER = HotSpot.WORST_FIRST
            .thenComparing(Comparator.comparingInt(HotSpot::count).reversed())
            .thenComparing(HotSpot::level)
            .thenComparing(HotSpot::element, StringUtil::naturalCompare);

    private record Key(MetricLevel level, String element) {
    }

    // The crossings of a run, by element, and the metrics of the run that have effective thresholds
    private record Collected(Map<Key, List<Crossing>> crossings, Set<Metric> withThresholds) {
    }

    private HotSpotFinder() {
    }

    /** The hot spots of the run, without acceptances: every value beyond a threshold counts */
    public static @NotNull HotSpotReport find(@NotNull MetricsRun current, @Nullable MetricsRun previous,
                                              @NotNull MetricsProfile profile) {
        return find(current, previous, profile, Acceptances.NONE, false);
    }

    /**
     * The hot spots of the run, compared with the previous one if any.
     *
     * @param acceptances  the acceptances of the project: a value they cover ({@link Acceptances#covers}) is left out
     *                     of its hot spot, and a hot spot left without values out of the report, unless
     *                     {@code showAccepted}
     * @param showAccepted whether the hot spots keep what is accepted, which they mark ({@link HotSpot#isAccepted})
     */
    public static @NotNull HotSpotReport find(@NotNull MetricsRun current, @Nullable MetricsRun previous,
                                              @NotNull MetricsProfile profile, @NotNull Acceptances acceptances,
                                              boolean showAccepted) {
        return find(current, previous, profile, acceptances, showAccepted, false, false);
    }

    /**
     * As {@link #find(MetricsRun, MetricsRun, MetricsProfile, Acceptances, boolean)}, for runs that may have measured
     * only some of the files, those changed since a reference ({@link MetricsRun#isPartial}). The values of the
     * packages, modules, file types and project of such a run cover only those files ({@link MetricLevel#isAggregate}):
     * when either run is partial, none of them is resolved, nor new or worse, as a value of some files says nothing
     * against one of all.
     *
     * @param partial         whether the run measured only some of the files: an element of the snapshot is then
     *                        resolved only if the run measured its file ({@link MeasuredFiles}), as it is not known to
     *                        be gone otherwise
     * @param snapshotPartial whether the snapshot did: a hot spot of an element that the snapshot does not have is then
     *                        new only if the snapshot measured its file, and not compared otherwise, with no change
     */
    public static @NotNull HotSpotReport find(@NotNull MetricsRun current, @Nullable MetricsRun previous,
                                              @NotNull MetricsProfile profile, @NotNull Acceptances acceptances,
                                              boolean showAccepted, boolean partial, boolean snapshotPartial) {
        final boolean noAggregates = partial || snapshotPartial;
        // the files of the elements of the run that a partial snapshot measured
        final MeasuredFiles measuredBefore =
                snapshotPartial && previous != null ? new MeasuredFiles(previous, current) : null;
        final Collected collectedNow = collect(current, profile);
        final Map<Key, List<Crossing>> now = collectedNow.crossings();
        final Set<Metric> withThresholds = collectedNow.withThresholds();
        final Collected collectedBefore = previous == null
                ? new Collected(new LinkedHashMap<>(), new HashSet<>()) : collect(previous, profile);
        final Map<Key, List<Crossing>> before = collectedBefore.crossings();
        final Set<Metric> withThresholdsBefore = collectedBefore.withThresholds();
        // A snapshot can come from another profile: only the metrics with values in both runs are compared
        final Set<Metric> compared = new HashSet<>(withThresholds);
        compared.retainAll(withThresholdsBefore);
        final Map<Key, List<Crossing>> comparedBefore = restrict(before, compared);
        final SmellFinder smells = new SmellFinder(current);
        final List<HotSpot> hotSpots = new ArrayList<>(now.size());
        int accepted = 0;
        for (Map.Entry<Key, List<Crossing>> entry : now.entrySet()) {
            ProgressManager.checkCanceled();
            final Key key = entry.getKey();
            final Map<Metric, Acceptance> found = acceptancesOf(acceptances, key.element(), entry.getValue());
            if (!found.isEmpty() && entry.getValue().stream().allMatch(crossing -> covered(found, crossing))) {
                accepted++;
            }
            final List<Crossing> kept = showAccepted ? entry.getValue()
                    : entry.getValue().stream().filter(crossing -> !covered(found, crossing)).toList();
            if (kept.isEmpty()) {
                continue;
            }
            final List<Crossing> crossings = kept.stream().sorted(CROSSING_ORDER).toList();
            final List<Crossing> keptCompared =
                    kept.stream().filter(crossing -> compared.contains(crossing.metric())).toList();
            final Change change = previous == null || noAggregates && key.level().isAggregate()
                    || measuredBefore != null && !measuredBefore.measuredFileOf(key.level(), key.element())
                    ? Change.NONE : change(keptCompared, comparedBefore.get(key), crossing -> covered(found, crossing));
            final Map<Metric, Acceptance> ofKept = new HashMap<>(found);
            ofKept.keySet().retainAll(kept.stream().map(Crossing::metric).toList());
            hotSpots.add(new HotSpot(key.level(), key.element(), crossings, change, ofKept,
                    smells.smellsOf(key.level(), key.element())));
        }
        hotSpots.sort(HOT_SPOT_ORDER);
        final int resolved =
                countResolved(comparedBefore, now, partial && previous != null
                        ? new MeasuredFiles(current, previous) : null, noAggregates);
        final int elementCount = elementCount(current);
        final boolean hasThresholds = !withThresholds.isEmpty();
        final boolean profileHasThresholds = hasEnabledThresholds(profile, null);
        final Set<Metric> calculated = current.getCalculatedMetrics();
        final boolean needsRecalculation = calculated != null
                && hasEnabledThresholds(profile, calculated);
        return new HotSpotReport(List.copyOf(hotSpots), elementCount, hasThresholds, profileHasThresholds,
                needsRecalculation, previous != null, resolved, accepted, showAccepted);
    }

    // The acceptances of the metrics of the crossings of an element, by metric
    private static Map<Metric, Acceptance> acceptancesOf(Acceptances acceptances, String element,
                                                         List<Crossing> crossings) {
        if (acceptances.isEmpty()) {
            return Map.of();
        }
        final Map<Metric, Acceptance> found = new HashMap<>();
        for (Crossing crossing : crossings) {
            final Acceptance acceptance = acceptances.get(crossing.metric(), element);
            if (acceptance != null) {
                found.put(crossing.metric(), acceptance);
            }
        }
        return found;
    }

    private static boolean covered(Map<Metric, Acceptance> found, Crossing crossing) {
        final Acceptance acceptance = found.get(crossing.metric());
        return acceptance != null && Acceptances.covers(acceptance, crossing.value(), crossing.limit());
    }

    // The elements with crossings in the snapshot that are not listed now (an element still listed is not resolved);
    // with a run that measured only part of the snapshot, those whose file it measured; and no aggregate when the value
    // of either run is partial
    private static int countResolved(Map<Key, List<Crossing>> comparedBefore, Map<Key, List<Crossing>> now,
                                     @Nullable MeasuredFiles measured, boolean noAggregates) {
        int resolved = 0;
        for (Key key : comparedBefore.keySet()) {
            if (now.containsKey(key) || noAggregates && key.level().isAggregate()) {
                continue;
            }
            if (measured == null || measured.covers(key.level(), key.element())) {
                resolved++;
            }
        }
        return resolved;
    }

    private static int elementCount(MetricsRun run) {
        int elementCount = 0;
        for (MetricLevel level : MetricLevel.values()) {
            elementCount += run.getResults(level).getMeasuredObjects().length;
        }
        return elementCount;
    }

    /**
     * @param calculated when not null, only the metrics outside this set count
     * @return whether some enabled metric of the profile has effective thresholds
     */
    private static boolean hasEnabledThresholds(MetricsProfile profile, @Nullable Set<Metric> calculated) {
        return profile.getMetricInstances().stream().anyMatch(instance ->
                instance.isEnabled()
                        && (calculated == null || !calculated.contains(instance.getMetric()))
                        && !ThresholdResolver.effectiveLimits(instance).isEmpty());
    }

    /**
     * @return the crossings of the given metrics, without the elements left with none
     */
    private static Map<Key, List<Crossing>> restrict(Map<Key, List<Crossing>> crossings, Set<Metric> metrics) {
        return keep(crossings, crossing -> metrics.contains(crossing.metric()));
    }

    // The crossings that pass the test, without the elements left with none, in the same order
    private static Map<Key, List<Crossing>> keep(Map<Key, List<Crossing>> crossings, Predicate<Crossing> test) {
        final Map<Key, List<Crossing>> kept = new LinkedHashMap<>();
        for (Map.Entry<Key, List<Crossing>> entry : crossings.entrySet()) {
            final List<Crossing> list = entry.getValue().stream().filter(test).toList();
            if (!list.isEmpty()) {
                kept.put(entry.getKey(), list);
            }
        }
        return kept;
    }

    private static Collected collect(MetricsRun run, MetricsProfile profile) {
        final Map<Key, List<Crossing>> crossings = new LinkedHashMap<>();
        final Set<Metric> withThresholds = new HashSet<>();
        for (MetricLevel level : MetricLevel.values()) {
            final MetricsResult results = run.getResults(level);
            final String[] elements = results.getMeasuredObjects();
            for (Metric metric : results.getMetrics()) {
                final List<Limit> limits = ThresholdResolver.warningLimits(profile.getMetricInstance(metric));
                if (limits.isEmpty()) {
                    continue;
                }
                withThresholds.add(metric);
                ProgressManager.checkCanceled();   // off the EDT, the results window may no longer want it
                for (String element : elements) {
                    final Double value = results.getValueForMetric(metric, element);
                    final Assessment assessment = ThresholdResolver.assess(limits, value);
                    if (assessment.severity().isProblem()) {
                        final Limit limit = Objects.requireNonNull(assessment.crossed());
                        crossings.computeIfAbsent(new Key(level, element), key -> new ArrayList<>()).add(
                                new Crossing(metric, value, limit, assessment.severity(),
                                        Crossing.excess(value, limit)));
                    }
                }
            }
        }
        return new Collected(crossings, withThresholds);
    }

    private static Severity worst(List<Crossing> crossings) {
        return crossings.stream().map(Crossing::severity).max(Comparator.naturalOrder()).orElse(Severity.NONE);
    }

    // An accepted crossing of the snapshot must not stand for one that is not accepted now: without a change of all the
    // crossings, those that no acceptance covers are compared on their own
    private static Change change(List<Crossing> now, @Nullable List<Crossing> before, Predicate<Crossing> accepted) {
        if (now.isEmpty()) {
            return Change.NONE;   // it only crosses metrics the snapshot does not have
        }
        if (before == null) {
            return Change.NEW;
        }
        final Predicate<Crossing> open = accepted.negate();
        return isWorse(now, before)
                || isWorse(now.stream().filter(open).toList(), before.stream().filter(open).toList())
                ? Change.WORSE : Change.NONE;
    }

    private static boolean isWorse(List<Crossing> now, List<Crossing> before) {
        return worst(now).compareTo(worst(before)) > 0 || now.size() > before.size()
                || now.stream().anyMatch(crossing -> before.stream().anyMatch(other -> isFurther(crossing, other)));
    }

    // The same metric, beyond the same side of its thresholds, with a value that is further from them
    private static boolean isFurther(Crossing now, Crossing before) {
        final Side side = now.limit().side();
        return now.metric().equals(before.metric()) && side == before.limit().side()
                && side.isCrossedBy(now.value(), before.value());
    }
}
