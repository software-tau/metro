package stau.metro.hotspots;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.MetricLevel;
import stau.metro.thresholds.Severity;

import java.util.List;

/**
 * An element with at least one metric beyond a threshold.
 *
 * @param crossings worst first
 */
public record HotSpot(@NotNull MetricLevel level, @NotNull String element, @NotNull List<Crossing> crossings,
                      @NotNull Change change) {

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
}
