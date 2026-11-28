package stau.metro.catalog;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;

/**
 * The group of a metric in the profile tree: a quality aspect, or {@code of(null)} for "Other".
 */
public record AspectSelection(@Nullable QualityAspect aspect) {

    public static @NotNull AspectSelection of(@Nullable QualityAspect aspect) {
        return new AspectSelection(aspect);
    }

    public static @Nullable QualityAspect aspectOf(@NotNull Metric metric) {
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric);
        return concept == null ? null : concept.aspect();
    }

    /**
     * @return the position of the metric's group in trees: the order of {@link QualityAspect}, "Other" last
     */
    public static int rank(@NotNull Metric metric) {
        final QualityAspect aspect = aspectOf(metric);
        return aspect == null ? QualityAspect.values().length : aspect.ordinal();
    }
}
