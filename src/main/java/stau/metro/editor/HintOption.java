package stau.metro.editor;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/// The options of the metric hints, each an `<option>` of the providers in the plugin descriptors with the same id and
/// default, switched on and off in Settings | Editor | Inlay Hints. Each metric option adds its metrics to the hint of
/// the elements that have a value for them, in the order of the constants. The others have no metrics: two filters, of
/// which [#ONLY_BEYOND_THRESHOLDS], the stricter one, rules when both are on, and how the metrics are named.
enum HintOption {

    CYCLOMATIC_COMPLEXITY("method.cc", true, List.of("method.cc")),
    COGNITIVE_COMPLEXITY("method.cognitive-complexity", true, List.of("method.cognitive-complexity")),
    NESTED_BLOCK_DEPTH("method.nbd", false, List.of("method.nbd")),
    METHOD_SOURCE_LINES("method.ncloc", false, List.of("method.ncloc")),
    WEIGHTED_METHOD_COMPLEXITY("class.wmc", true, List.of("class.wmc")),
    CLASS_SOURCE_LINES("class.ncloc", false, List.of("class.ncloc", "interface.ncloc")),
    /// Shows no hint for an element, such as a getter, while every value of it is far from its thresholds
    /// ([ProfileLimits#isFar]); otherwise the hint has all its values.
    SKIP_FAR_FROM_THRESHOLDS("skip-far-from-thresholds", true, List.of()),
    /// Shows a hint only for an element with a value beyond a threshold, and in it only the values beyond one.
    ONLY_BEYOND_THRESHOLDS("only-beyond-thresholds", false, List.of()),
    /// Names the metrics by their abbreviations, as the columns of the results do, instead of by their short names.
    ABBREVIATIONS("abbreviations", false, List.of());

    private final @NonNls String id;
    private final boolean enabledByDefault;
    private final List<String> metricIds;

    HintOption(@NonNls String id, boolean enabledByDefault, List<String> metricIds) {
        this.id = id;
        this.enabledByDefault = enabledByDefault;
        this.metricIds = metricIds;
    }

    /// The `optionId` of the option in the plugin descriptors.
    @NonNls
    @NotNull String id() {
        return id;
    }

    /// Whether the option is on until the user changes it: the `enabledByDefault` of the descriptors.
    boolean isEnabledByDefault() {
        return enabledByDefault;
    }

    /// The ids of the [LocalMetrics] the option shows; none for an option that is not of a metric.
    @NotNull List<String> metricIds() {
        return metricIds;
    }
}
