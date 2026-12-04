package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.thresholds.Severity;

/**
 * One measured element of a chart: its value now and in the snapshot (null when there is none) and their zones
 * ({@link Severity#NONE} without a value or without thresholds).
 *
 * @param name    what finds the element in the results table
 * @param display the text to show for it when that is not the name, as for a file type; null otherwise
 */
public record ChartElement(@NotNull String name, @Nullable Double current, @Nullable Double previous,
                           @NotNull Severity currentZone, @NotNull Severity previousZone, @Nullable String display) {

    public ChartElement(@NotNull String name, @Nullable Double current, @Nullable Double previous,
                        @NotNull Severity currentZone, @NotNull Severity previousZone) {
        this(name, current, previous, currentZone, previousZone, null);
    }

    public @NotNull String shownName() {
        return display == null ? name : display;
    }
}
