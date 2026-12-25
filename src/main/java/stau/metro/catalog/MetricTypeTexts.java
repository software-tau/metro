package stau.metro.catalog;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.i18n.MetricHelpBundle;

/// What the Total and Average rows of the results show for a metric, which its [Aggregation] and whether it is
/// recursive decide: the help of the metric says it after the label "Totals:". The bundle keys keep the names of the
/// former metric types (`count`, `score`, `average`, `ratio`, `recursivecount`, `recursiveratio`).
public final class MetricTypeTexts {

    private MetricTypeTexts() {
    }

    public static @NotNull @NonNls String key(@NotNull Aggregation aggregation, boolean recursive) {
        return "type." + word(aggregation, recursive) + ".description";
    }

    /// The text of the bundle key for the metric's kind; when the bundle has no such key, the bare kind word (for
    /// example `count`) is returned instead.
    public static @NotNull @Nls String description(@NotNull Metric metric) {
        final String description = MetricHelpBundle.find(key(metric.getAggregation(), metric.isRecursive()));
        return description != null ? description : word(metric.getAggregation(), metric.isRecursive());
    }

    private static @NonNls String word(Aggregation aggregation, boolean recursive) {
        final String word = switch (aggregation) {
            case SUM -> "count";
            case NONE -> "score";
            case AVERAGE -> "average";
            case RATIO -> "ratio";
        };
        return recursive ? "recursive" + word : word;
    }
}
