package stau.metro.thresholds;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.catalog.Thresholds;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;

import java.util.ArrayList;
import java.util.List;

/**
 * Combines the thresholds of a profile with the reference thresholds of the metrics catalog: a profile inherits the
 * catalog unless it sets its own value or switches a threshold off.
 */
public final class ThresholdResolver {

    private ThresholdResolver() {
    }

    public static @NotNull List<Limit> effectiveLimits(@NotNull MetricInstance instance) {
        final Metric metric = instance.getMetric();
        final List<Limit> limits = new ArrayList<>(4);
        for (Side side : Side.values()) {
            for (ThresholdLevel level : ThresholdLevel.values()) {
                final ThresholdSetting setting = instance.getThreshold(side, level);
                if (setting instanceof ThresholdSetting.Custom custom) {
                    final double value = isRatio(metric) ? custom.value() / 100.0 : custom.value();
                    limits.add(new Limit(side, level, value, Source.PROFILE));
                } else if (setting instanceof ThresholdSetting.Inherit) {
                    final Double reference = referenceValue(metric, side, level);
                    if (reference != null) {
                        limits.add(new Limit(side, level, reference, Source.REFERENCE));
                    }
                }
            }
        }
        return List.copyOf(limits);
    }

    /**
     * The one rule deciding whether a value counts as a warning: the limits of a metric as it was calculated in a
     * run, whether or not the profile has it enabled now (a run is a snapshot; disabling a metric afterwards does not
     * change it). The warnings filter, the hot spots and the cell painting all go through it.
     *
     * @return the effective limits of the instance, none when there is no instance
     */
    public static @NotNull List<Limit> warningLimits(@Nullable MetricInstance instance) {
        return instance == null ? List.of() : effectiveLimits(instance);
    }

    public static @NotNull Assessment assess(@NotNull MetricInstance instance, @Nullable Double value) {
        if (value == null || value.isNaN()) {
            return Assessment.NONE;
        }
        return assess(warningLimits(instance), value);
    }

    /**
     * The rule of {@link #assess(MetricInstance, Double)} for limits already resolved with {@link #effectiveLimits},
     * so that callers valuing many values of one metric resolve its limits once.
     */
    public static @NotNull Assessment assess(@NotNull List<Limit> limits, @Nullable Double value) {
        if (value == null || value.isNaN() || limits.isEmpty()) {
            return Assessment.NONE;
        }
        Limit crossed = null;
        for (Limit limit : limits) {
            if (limit.side().isCrossedBy(value, limit.value())
                    && (crossed == null
                    || limit.level() == ThresholdLevel.ERROR && crossed.level() == ThresholdLevel.WARNING)) {
                crossed = limit;
            }
        }
        final Severity severity = crossed == null ? Severity.OK
                : crossed.level() == ThresholdLevel.ERROR ? Severity.ERROR : Severity.WARNING;
        return new Assessment(severity, crossed, limits);
    }

    /**
     * @return the catalog value of a threshold (a fraction for ratios), or null if the catalog has none
     */
    public static @Nullable Double referenceValue(@NotNull Metric metric, @NotNull Side side,
                                                  @NotNull ThresholdLevel level) {
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric.getId());
        if (concept == null || referenceSide(concept) != side) {
            return null;
        }
        final Thresholds thresholds = concept.thresholdsFor(metric.getId());
        if (thresholds == null) {
            return null;
        }
        return level == ThresholdLevel.WARNING ? thresholds.warn() : thresholds.error();
    }

    private static @Nullable Side referenceSide(MetricConcept concept) {
        return switch (concept.direction()) {
            case HIGHER_IS_WORSE -> Side.ABOVE;
            case HIGHER_IS_BETTER -> Side.BELOW;
            case NEUTRAL -> null;
        };
    }

    private static boolean isRatio(Metric metric) {
        return metric.getAggregation() == Aggregation.RATIO;
    }
}
