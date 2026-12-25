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
 *
 * @param kotlinOnly whether only Kotlin code has a value ({@code language="kotlin"} in the catalog)
 * @param notes      the shared notes its help shows, in the order of the catalog, each one once
 * @param page       the path of its page at {@link #PAGES_URL}, such as {@code metricas/size/lines-of-code}, or null
 */
public record MetricConcept(@NotNull String id,
                            @NotNull QualityAspect aspect,
                            @NotNull Direction direction,
                            boolean essential,
                            @NotNull List<String> metricIds,
                            @NotNull Map<String, Thresholds> thresholds,
                            @NotNull List<Reference> references,
                            boolean kotlinOnly,
                            @NotNull List<SharedNote> notes,
                            @Nullable String page) {

    /**
     * The texts every concept has: what the metric is, in one sentence, and how it is counted.
     */
    @NonNls
    public static final List<String> TEXT_FIELDS = List.of("summary", "description");

    /**
     * The texts a concept has only when there is something to say: the rest of the count, what it does with Kotlin
     * code, whether a value is bad, what to do about it and why the number matters.
     */
    @NonNls
    public static final List<String> OPTIONAL_TEXT_FIELDS =
            List.of("details", "kotlin", "interpretation", "action", "purpose");

    /**
     * The site with a page for most concepts.
     */
    @NonNls
    public static final String PAGES_URL = "https://metrics.stau.me/";

    public @Nullable Thresholds thresholdsFor(@NotNull String metricId) {
        return thresholds.get(metricId);
    }

    /**
     * @return the MetricHelpBundle key of one of the texts of this concept, e.g. {@code concept.<id>.summary}
     */
    public @NotNull @NonNls String textKey(@NotNull @NonNls String field) {
        return "concept." + id + "." + field;
    }

    /**
     * @param field one of {@link #TEXT_FIELDS} or {@link #OPTIONAL_TEXT_FIELDS}
     * @return that text of this concept in the language of the plugin, as trusted HTML of the help bundle; null when
     * the bundle does not have it or has it blank
     */
    public @Nullable @Nls String text(@NotNull @NonNls String field) {
        final String text = MetricHelpBundle.find(textKey(field));
        return text == null || text.isBlank() ? null : text;
    }

    public @Nullable @Nls String summary() {
        return text("summary");
    }

    public @Nullable @Nls String description() {
        return text("description");
    }

    public @Nullable @Nls String details() {
        return text("details");
    }

    public @Nullable @Nls String kotlin() {
        return text("kotlin");
    }

    public @Nullable @Nls String interpretation() {
        return text("interpretation");
    }

    public @Nullable @Nls String action() {
        return text("action");
    }

    public @Nullable @Nls String purpose() {
        return text("purpose");
    }

    /**
     * @return the address of the page of this concept, or null if it has none
     */
    public @Nullable @NonNls String pageUrl() {
        return page == null ? null : PAGES_URL + page + "/";
    }
}
