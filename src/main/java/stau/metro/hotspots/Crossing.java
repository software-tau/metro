package stau.metro.hotspots;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.profile.Side;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;

import java.util.Comparator;

/**
 * One metric of an element beyond a threshold: its value, the worst limit it crosses and by how much.
 *
 * @param excess relative excess over the limit (see {@link #excess})
 */
public record Crossing(@NotNull Metric metric, double value, @NotNull Limit limit, @NotNull Severity severity,
                       double excess) {

    /**
     * The largest excess first. A plain distance to a limit of 0 cannot be compared with a share of a limit (15 cycles
     * over 0 are not 1500 %), so those go after every relative excess, the largest first among them.
     */
    public static final Comparator<Crossing> LARGEST_EXCESS_FIRST =
            Comparator.comparing((Crossing crossing) -> !crossing.isRelative())
                    .thenComparing(Comparator.<Crossing>comparingDouble(Crossing::excess).reversed());
    /** The errors first and, among those of a severity, {@link #LARGEST_EXCESS_FIRST} */
    public static final Comparator<Crossing> WORST_FIRST =
            Comparator.comparing(Crossing::severity).reversed().thenComparing(LARGEST_EXCESS_FIRST);

    /** @return whether the excess is a share of the limit, and not the plain distance to a limit of 0 */
    public boolean isRelative() {
        return isRelative(limit);
    }

    /** @return whether the excess over the limit is a share of it, and not the plain distance to a limit of 0 */
    public static boolean isRelative(@NotNull Limit limit) {
        return limit.value() != 0;
    }

    /**
     * @return (value − limit) / |limit| for "above" limits, (limit − value) / |limit| for "below" limits, and the
     * plain distance when the limit is 0
     */
    public static double excess(double value, @NotNull Limit limit) {
        final double over = limit.side() == Side.ABOVE ? value - limit.value() : limit.value() - value;
        return isRelative(limit) ? over / Math.abs(limit.value()) : Math.abs(over);
    }
}
