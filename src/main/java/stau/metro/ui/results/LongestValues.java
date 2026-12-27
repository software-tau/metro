package stau.metro.ui.results;

import com.intellij.openapi.progress.ProgressManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.run.MetricsResult;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/// The values of a metric whose texts are the longest ones of its column, for the width of the column. A number cut by
/// the edge of its cell reads as another number, so every value counts, also those of the rows that a filter hides.
///
/// It is found with the rows of the table, off the EDT for a large one: there is one value for each length that the
/// texts have, by their sign and their digits, and only those few have to be measured.
///
/// @param alone    those without a change, or without a comparison
/// @param added    those that only the results have, in a comparison
/// @param removed  those that only the snapshot has
/// @param earlier  those of the snapshot that are another one in the results
/// @param later    what those are in the results
/// @param least    the least value of the results; positive infinity without any
/// @param greatest the greatest value of the results; negative infinity without any
record LongestValues(@NotNull Collection<Double> alone, @NotNull Collection<Double> added,
                     @NotNull Collection<Double> removed, @NotNull Collection<Double> earlier,
                     @NotNull Collection<Double> later, double least, double greatest) {

    /// Works them out, in any thread, for each metric.
    ///
    /// @param elements    the elements of the results and of the snapshot
    /// @param notCompared those of the results whose value is shown alone ([MetricTableModel.Rows#notCompared])
    static @NotNull Map<Metric, LongestValues> of(@NotNull Collection<Metric> metrics,
                                                  @NotNull Collection<String> elements,
                                                  @NotNull MetricsResult results,
                                                  @Nullable MetricsResult snapshotResults,
                                                  @NotNull Set<String> notCompared) {
        final Map<Metric, LongestValues> byMetric = new HashMap<>();
        for (Metric metric : metrics) {
            ProgressManager.checkCanceled();
            final Search search = new Search(metric);
            for (String element : elements) {
                final Double current = results.getValueForMetric(metric, element);
                search.add(current, snapshotResults == null || notCompared.contains(element) ? current
                        : snapshotResults.getValueForMetric(metric, element));
            }
            byMetric.put(metric, search.found());
        }
        return byMetric;
    }

    private static final class Search {

        private final Metric metric;
        // A value for each length
        private final Map<Long, Double> alone = new HashMap<>();
        private final Map<Long, Double> added = new HashMap<>();
        private final Map<Long, Double> removed = new HashMap<>();
        private final Map<Long, Double> earlier = new HashMap<>();
        private final Map<Long, Double> later = new HashMap<>();
        private double least = Double.POSITIVE_INFINITY;
        private double greatest = Double.NEGATIVE_INFINITY;

        Search(Metric metric) {
            this.metric = metric;
        }

        void add(@Nullable Double current, @Nullable Double previous) {
            if (current != null) {
                least = Math.min(least, current);
                greatest = Math.max(greatest, current);
                if (previous == null) {
                    added.putIfAbsent(lengthOf(current), current);
                } else if (previous.equals(current)) {
                    alone.putIfAbsent(lengthOf(current), current);
                } else {
                    earlier.putIfAbsent(lengthOf(previous), previous);
                    later.putIfAbsent(lengthOf(current), current);
                }
            } else if (previous != null) {
                removed.putIfAbsent(lengthOf(previous), previous);
            }
        }

        // The same number for the values whose texts have the same signs and as many digits
        private long lengthOf(double value) {
            final Double saturation = metric.getSaturation();
            if (!Double.isFinite(value) || saturation != null && value >= saturation) {
                return Double.hashCode(Double.isFinite(value) ? Double.MAX_VALUE : value);
            }
            // rounded as the text is: 999.999 has a digit more than 999.99
            final double percent = metric.getAggregation() == Aggregation.RATIO ? 100 : 1;
            final double shown = Math.rint(Math.abs(value) * percent * 100) / 100;
            final long digits = shown < 10 ? 1 : (long) Math.floor(Math.log10(shown)) + 1;
            return digits * 4 + (value == Math.rint(value) ? 2 : 0) + (value < 0 ? 1 : 0);
        }

        LongestValues found() {
            return new LongestValues(alone.values(), added.values(), removed.values(), earlier.values(),
                    later.values(), least, greatest);
        }
    }
}
