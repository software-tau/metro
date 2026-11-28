package stau.metro.catalog;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetricHelpBundle;

import java.util.List;
import java.util.Map;

/**
 * A metric concept groups the variants of one metric at several levels (method, class, package…), which share their
 * explanation.
 */
public record MetricConcept(@NotNull String id,
                            @NotNull QualityAspect aspect,
                            @NotNull Direction direction,
                            boolean essential,
                            @NotNull List<String> metricIds,
                            @NotNull Map<String, Thresholds> thresholds,
                            @NotNull List<Reference> references) {

    @NonNls
    public static final List<String> TEXT_FIELDS = List.of("summary", "description", "purpose", "interpretation");

    public @Nullable Thresholds thresholdsFor(@NotNull String metricId) {
        return thresholds.get(metricId);
    }

    /**
     * @return the MetricHelpBundle key of one of the texts of this concept, e.g. {@code concept.<id>.summary}
     */
    public @NotNull @NonNls String textKey(@NotNull @NonNls String field) {
        return "concept." + id + "." + field;
    }

    public @Nullable @Nls String summary() {
        return MetricHelpBundle.find(textKey("summary"));
    }

    public @Nullable @Nls String description() {
        return MetricHelpBundle.find(textKey("description"));
    }

    public @Nullable @Nls String purpose() {
        return MetricHelpBundle.find(textKey("purpose"));
    }

    public @Nullable @Nls String interpretation() {
        return MetricHelpBundle.find(textKey("interpretation"));
    }
}
