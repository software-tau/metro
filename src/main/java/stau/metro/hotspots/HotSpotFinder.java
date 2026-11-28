package stau.metro.hotspots;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.ThresholdResolver;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Finds the elements beyond a threshold in a metrics run, with the same rule and profile as the icons of the results
 * table, and compares them with a snapshot.
 */
public final class HotSpotFinder {

    private static final Comparator<Crossing> WORST_FIRST = Comparator.comparing(Crossing::severity).reversed()
            .thenComparing(Comparator.<Crossing>comparingDouble(Crossing::excess).reversed())
            .thenComparing(crossing -> crossing.metric().getId());
    private static final Comparator<HotSpot> HOT_SPOT_ORDER = Comparator.comparing(HotSpot::severity).reversed()
            .thenComparing(Comparator.comparingDouble(HotSpot::maxExcess).reversed())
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

    public static @NotNull HotSpotReport find(@NotNull MetricsRun current, @Nullable MetricsRun previous,
                                              @NotNull MetricsProfile profile) {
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
        final Map<Key, List<Crossing>> comparedNow = restrict(now, compared);
        final Map<Key, List<Crossing>> comparedBefore = restrict(before, compared);
        final List<HotSpot> hotSpots = new ArrayList<>(now.size());
        for (Map.Entry<Key, List<Crossing>> entry : now.entrySet()) {
            final List<Crossing> crossings = entry.getValue().stream().sorted(WORST_FIRST).toList();
            final Change change = previous == null
                    ? Change.NONE : change(comparedNow.get(entry.getKey()), comparedBefore.get(entry.getKey()));
            hotSpots.add(new HotSpot(entry.getKey().level(), entry.getKey().element(), crossings, change));
        }
        hotSpots.sort(HOT_SPOT_ORDER);
        final int resolved = countResolved(comparedBefore, now);
        final int elementCount = elementCount(current);
        final boolean hasThresholds = !withThresholds.isEmpty();
        final boolean profileHasThresholds = hasEnabledThresholds(profile, null);
        final Set<Metric> calculated = current.getCalculatedMetrics();
        final boolean needsRecalculation = calculated != null
                && hasEnabledThresholds(profile, calculated);
        return new HotSpotReport(List.copyOf(hotSpots), elementCount, hasThresholds, profileHasThresholds,
                needsRecalculation, previous != null, resolved);
    }

    // The elements with crossings in the snapshot that are not listed now (an element still listed is not resolved)
    private static int countResolved(Map<Key, List<Crossing>> comparedBefore, Map<Key, List<Crossing>> now) {
        int resolved = 0;
        for (Key key : comparedBefore.keySet()) {
            if (!now.containsKey(key)) {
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
                final MetricInstance instance = profile.getMetricInstance(metric);
                if (instance == null) {
                    continue;
                }
                final List<Limit> limits = ThresholdResolver.effectiveLimits(instance);
                if (limits.isEmpty()) {
                    continue;
                }
                withThresholds.add(metric);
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

    private static Change change(@Nullable List<Crossing> now, @Nullable List<Crossing> before) {
        if (now == null) {
            return Change.NONE;   // it only crosses metrics the snapshot does not have
        }
        if (before == null) {
            return Change.NEW;
        }
        return worst(now).compareTo(worst(before)) > 0 || now.size() > before.size()
                ? Change.WORSE : Change.NONE;
    }
}
