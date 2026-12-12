package stau.metro.thresholds;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.catalog.Direction;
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

    /**
     * @return the limits that apply: those of the profile and the inherited ones of the catalog that do not contradict
     * a limit the profile sets (see {@link #withoutInvertedReferences})
     */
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
        return withoutInvertedReferences(limits);
    }

    /**
     * On each side the error must be stricter than the warning, that is, beyond it in the direction of the side. When
     * the user sets one of the two and the one inherited from the catalog is not in its place relative to it, the
     * inherited one is dropped: the limit the user chose rules. Two limits of the same origin are left as they are:
     * the catalog is coherent, and the contradictions of a profile are for its editor to refuse.
     */
    static @NotNull List<Limit> withoutInvertedReferences(@NotNull List<Limit> limits) {
        final List<Limit> kept = new ArrayList<>(limits);
        for (Side side : Side.values()) {
            final Limit warning = find(limits, side, ThresholdLevel.WARNING);
            final Limit error = find(limits, side, ThresholdLevel.ERROR);
            if (warning == null || error == null || warning.source() == error.source()
                    || side.isCrossedBy(error.value(), warning.value())) {
                continue;
            }
            kept.remove(warning.source() == Source.REFERENCE ? warning : error);
        }
        return List.copyOf(kept);
    }

    private static @Nullable Limit find(List<Limit> limits, Side side, ThresholdLevel level) {
        for (Limit limit : limits) {
            if (limit.side() == side && limit.level() == level) {
                return limit;
            }
        }
        return null;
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

    /**
     * The direction of a metric: that of its concept in the catalog; for a metric whose higher values are neither worse
     * nor better there, or one the catalog does not know, the one its limits give when they are all on one side, as the
     * reference side of a concept gives its limits ({@link #referenceSide}): worse higher when they are all above,
     * better higher when they are all below; neutral without limits or with limits on both sides.
     *
     * @param limits the limits that apply to the metric ({@link #effectiveLimits})
     */
    public static @NotNull Direction direction(@NotNull Metric metric, @NotNull List<Limit> limits) {
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric.getId());
        if (concept != null && concept.direction() != Direction.NEUTRAL) {
            return concept.direction();
        }
        final boolean above = limits.stream().anyMatch(limit -> limit.side() == Side.ABOVE);
        final boolean below = limits.stream().anyMatch(limit -> limit.side() == Side.BELOW);
        if (above == below) {
            return Direction.NEUTRAL;
        }
        return above ? Direction.HIGHER_IS_WORSE : Direction.HIGHER_IS_BETTER;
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
