package stau.metro.hotspots;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/// Names the design smells of the elements of a run that has ended, from the values it has: it calculates no metric.
///
/// A rule is judged only when none of its metrics failed or is partial in the run, as values without some file could
/// hide the smell or invent it. An element without a value for one of the metrics, also because the run did not
/// calculate it, does not have the smell.
final class SmellFinder {

    private final MetricsRun run;
    // The smells whose rule can be judged in the run, by level; a level without any is missing
    private final Map<MetricLevel, List<DesignSmell>> judged = new EnumMap<>(MetricLevel.class);

    SmellFinder(@NotNull MetricsRun run) {
        this.run = run;
        for (MetricLevel level : MetricLevel.values()) {
            final List<DesignSmell> smells = DesignSmell.of(level).stream().filter(this::canJudge).toList();
            if (!smells.isEmpty()) {
                judged.put(level, smells);
            }
        }
    }

    private boolean canJudge(DesignSmell smell) {
        return Collections.disjoint(smell.metrics(), run.getFailedMetrics())
                && Collections.disjoint(smell.metrics(), run.getPartialMetrics());
    }

    /// The smells of the element, in the order of [DesignSmell]; empty when it has none.
    @NotNull List<DetectedSmell> smellsOf(@NotNull MetricLevel level, @NotNull String element) {
        final List<DesignSmell> smells = judged.get(level);
        if (smells == null) {
            return List.of();
        }
        final MetricsResult results = run.getResults(level);
        final List<DetectedSmell> found = new ArrayList<>(1);
        for (DesignSmell smell : smells) {
            for (List<DesignSmell.Condition> alternative : smell.alternatives()) {
                final List<DetectedSmell.Evidence> evidence = evidenceOf(alternative, results, element);
                if (evidence != null) {
                    found.add(new DetectedSmell(smell, evidence));
                    break;
                }
            }
        }
        return List.copyOf(found);
    }

    // The values of the element that meet the conditions; null when one is not met or has no value
    private static @Nullable List<DetectedSmell.Evidence> evidenceOf(List<DesignSmell.Condition> conditions,
                                                                     MetricsResult results, String element) {
        final List<DetectedSmell.Evidence> evidence = new ArrayList<>(conditions.size());
        for (DesignSmell.Condition condition : conditions) {
            final Double value = results.getValueForMetric(condition.metric(), element);
            if (value == null || !condition.isMetBy(value)) {
                return null;
            }
            evidence.add(new DetectedSmell.Evidence(condition, value));
        }
        return evidence;
    }
}
