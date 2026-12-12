package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.thresholds.Severity;

/**
 * One measured element of a chart: its value now and in the snapshot (null when there is none) and their zones
 * ({@link Severity#NONE} without a value or without thresholds).
 *
 * @param name        what finds the element in the results table
 * @param display     the text to show for it when that is not the name, as for a file type; null otherwise
 * @param notCompared whether the element is not compared with the snapshot, whose value of it, if any, is not given:
 *                    a snapshot of the files changed since a reference measured none of its file, so it is not new,
 *                    or it is an aggregate, which a comparison with a run or a snapshot of those files never compares
 */
public record ChartElement(@NotNull String name, @Nullable Double current, @Nullable Double previous,
                           @NotNull Severity currentZone, @NotNull Severity previousZone, @Nullable String display,
                           boolean notCompared) {

    public ChartElement(@NotNull String name, @Nullable Double current, @Nullable Double previous,
                        @NotNull Severity currentZone, @NotNull Severity previousZone, @Nullable String display) {
        this(name, current, previous, currentZone, previousZone, display, false);
    }

    public ChartElement(@NotNull String name, @Nullable Double current, @Nullable Double previous,
                        @NotNull Severity currentZone, @NotNull Severity previousZone) {
        this(name, current, previous, currentZone, previousZone, null);
    }

    public @NotNull String shownName() {
        return display == null ? name : display;
    }
}
