package stau.metro.hotspots;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.thresholds.Severity;

import java.util.List;
import java.util.Map;

/**
 * An element with at least one metric beyond a threshold.
 *
 * @param crossings   worst first
 * @param acceptances the acceptances of the project for the metrics of the crossings, by metric, whether they cover
 *                    the value or it got worse
 * @param smells      the design smells of the element, whatever its crossings and acceptances are
 */
public record HotSpot(@NotNull MetricLevel level, @NotNull String element, @NotNull List<Crossing> crossings,
                      @NotNull Change change, @NotNull Map<Metric, Acceptance> acceptances,
                      @NotNull List<DetectedSmell> smells) {

    public HotSpot {
        acceptances = Map.copyOf(acceptances);
        smells = List.copyOf(smells);
    }

    /** A hot spot without design smells */
    public HotSpot(@NotNull MetricLevel level, @NotNull String element, @NotNull List<Crossing> crossings,
                   @NotNull Change change, @NotNull Map<Metric, Acceptance> acceptances) {
        this(level, element, crossings, change, acceptances, List.of());
    }

    /** A hot spot without acceptances or design smells */
    public HotSpot(@NotNull MetricLevel level, @NotNull String element, @NotNull List<Crossing> crossings,
                   @NotNull Change change) {
        this(level, element, crossings, change, Map.of());
    }

    public @NotNull Severity severity() {
        return crossings.get(0).severity();
    }

    public int count() {
        return crossings.size();
    }

    public double maxExcess() {
        return crossings.stream().mapToDouble(Crossing::excess).max().orElse(0);
    }

    /** @return the crossing with the largest excess, the first of them in the order of the crossings */
    public @NotNull Crossing mostExceeded() {
        Crossing most = crossings.get(0);
        for (Crossing crossing : crossings) {
            if (crossing.excess() > most.excess()) {
                most = crossing;
            }
        }
        return most;
    }

    /** @return the acceptance of the metric of a crossing, whether it covers the value or not; null if it has none */
    public @Nullable Acceptance acceptanceOf(@NotNull Crossing crossing) {
        return acceptances.get(crossing.metric());
    }

    /** @return whether an acceptance covers the value of the crossing ({@link Acceptances#covers}) */
    public boolean isAccepted(@NotNull Crossing crossing) {
        final Acceptance acceptance = acceptanceOf(crossing);
        return acceptance != null && Acceptances.covers(acceptance, crossing.value(), crossing.limit());
    }

    /** @return whether acceptances cover every crossing */
    public boolean isAccepted() {
        return crossings.stream().allMatch(this::isAccepted);
    }
}
