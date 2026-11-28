package stau.metro.thresholds;

import org.jetbrains.annotations.NotNull;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;

/**
 * An effective threshold of a metric, in the units of its computed values (fractions for ratios).
 */
public record Limit(@NotNull Side side, @NotNull ThresholdLevel level, double value, @NotNull Source source) {
}
