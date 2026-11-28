package stau.metro.hotspots;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.profile.Side;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;

/**
 * One metric of an element beyond a threshold: its value, the worst limit it crosses and by how much.
 *
 * @param excess relative excess over the limit (see {@link #excess})
 */
public record Crossing(@NotNull Metric metric, double value, @NotNull Limit limit, @NotNull Severity severity,
                       double excess) {

    /**
     * @return (value − limit) / |limit| for "above" limits, (limit − value) / |limit| for "below" limits, and the
     * plain distance when the limit is 0
     */
    public static double excess(double value, @NotNull Limit limit) {
        final double over = limit.side() == Side.ABOVE ? value - limit.value() : limit.value() - value;
        return limit.value() == 0 ? Math.abs(over) : over / Math.abs(limit.value());
    }
}
