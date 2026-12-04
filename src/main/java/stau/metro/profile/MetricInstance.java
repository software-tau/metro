package stau.metro.profile;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;

import java.util.Arrays;
import java.util.Comparator;
import java.util.Objects;

/// A metric as one profile has it: whether it is enabled and how each of its four thresholds is set. Two instances
/// are equal when their metrics have the same id. Instances are ordered by level (the project first), then by the
/// display name of the metric: the order of a profile.
public final class MetricInstance implements Comparable<MetricInstance> {

    public static final MetricInstance[] EMPTY_ARRAY = {};

    private static final Comparator<MetricInstance> ORDER = Comparator
            .comparing((MetricInstance instance) -> instance.metric.getLevel()).reversed()
            .thenComparing(instance -> instance.metric.getDisplayName(), String.CASE_INSENSITIVE_ORDER)
            .thenComparing(instance -> instance.metric.getId());

    private final Metric metric;
    private boolean enabled = false;
    private final ThresholdSetting[][] thresholds = new ThresholdSetting[Side.values().length][ThresholdLevel.values().length];

    public MetricInstance(Metric metric) {
        this.metric = Objects.requireNonNull(metric);
        resetThresholds();
    }

    public MetricInstance(MetricInstance copy) {
        this(copy.metric);
        copyFrom(copy);
    }

    /// Takes the enabled flag and the thresholds of `o`, which is an instance of the same metric.
    public void copyFrom(MetricInstance o) {
        enabled = o.enabled;
        for (int side = 0; side < thresholds.length; side++) {
            System.arraycopy(o.thresholds[side], 0, thresholds[side], 0, thresholds[side].length);
        }
    }

    /// Makes the four thresholds inherit the catalog, as in a profile that never changed them. The metric stays as
    /// enabled or disabled as it was.
    public void resetThresholds() {
        for (ThresholdSetting[] row : thresholds) {
            Arrays.fill(row, ThresholdSetting.INHERIT);
        }
    }

    @Override
    public int compareTo(@NotNull MetricInstance o) {
        return ORDER.compare(this, o);
    }

    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof MetricInstance other && metric.getId().equals(other.metric.getId());
    }

    @Override
    public int hashCode() {
        return metric.getId().hashCode();
    }

    public Metric getMetric() {
        return metric;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    @NotNull
    public ThresholdSetting getThreshold(@NotNull Side side, @NotNull ThresholdLevel level) {
        return thresholds[side.ordinal()][level.ordinal()];
    }

    public void setThreshold(@NotNull Side side, @NotNull ThresholdLevel level, @NotNull ThresholdSetting setting) {
        thresholds[side.ordinal()][level.ordinal()] = Objects.requireNonNull(setting);
    }

    public String toString() {
        return metric.getDisplayName();
    }
}
