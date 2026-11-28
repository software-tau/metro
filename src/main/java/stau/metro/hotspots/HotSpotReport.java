package stau.metro.hotspots;

import org.jetbrains.annotations.NotNull;
import stau.metro.thresholds.Severity;

import java.util.List;

/**
 * What the Summary tab shows.
 *
 * @param hotSpots      worst first
 * @param elementCount  measured elements in every level of the run
 * @param hasThresholds some metric of the run has effective thresholds
 * @param profileHasThresholds some enabled metric of the profile has effective thresholds, whether or not the run
 *                      measured it
 * @param needsRecalculation some enabled metric of the profile has effective thresholds and was not calculated by
 *                      the run; false when the run does not know what it calculated
 * @param resolvedCount elements that were hot spots in the snapshot and no longer are, judged only with the metrics
 *                      that both runs have
 */
public record HotSpotReport(@NotNull List<HotSpot> hotSpots, int elementCount, boolean hasThresholds,
                            boolean profileHasThresholds, boolean needsRecalculation, boolean hasSnapshot,
                            int resolvedCount) {

    /**
     * A report that takes {@code profileHasThresholds} equal to {@code hasThresholds}, as if every metric with
     * thresholds got values. {@link HotSpotFinder} gives the two separately.
     */
    public HotSpotReport(@NotNull List<HotSpot> hotSpots, int elementCount, boolean hasThresholds,
                         boolean hasSnapshot, int resolvedCount) {
        this(hotSpots, elementCount, hasThresholds, hasThresholds, false, hasSnapshot, resolvedCount);
    }

    public int errorCount() {
        return (int) hotSpots.stream().filter(hotSpot -> hotSpot.severity() == Severity.ERROR).count();
    }
}
