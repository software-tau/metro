package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.run.LeftOut;
import stau.metro.run.MetricsResult;
import stau.metro.thresholds.Limit;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The values of one column of the results over the runs of the history with the same scope and profile, and the run
 * shown: what the results give to the evolution chart ({@link ChartsProvider#createEvolutionDialog}).
 *
 * @param metric  the metric of the column
 * @param element the key of the element of the selected row, whose own value is followed; null when no row was
 *                selected
 * @param points  one per run, oldest first
 * @param limits  the thresholds that the profile of the results gives the metric, which tell how the value of the
 *                element is
 * @param leftOut how many runs of the history are not points, by why: joined with the run shown, what they were
 *                measured with would show as a change of the code; without zeros
 */
public record EvolutionData(@NotNull Metric metric, @Nullable String element, @NotNull List<Point> points,
                            @NotNull List<Limit> limits, @NotNull Map<LeftOut, Integer> leftOut) {

    public EvolutionData {
        points = List.copyOf(points);
        limits = List.copyOf(limits);
        leftOut = Map.copyOf(leftOut);
    }

    public EvolutionData(@NotNull Metric metric, @Nullable String element, @NotNull List<Point> points) {
        this(metric, element, points, List.of(), Map.of());
    }

    @NotNull EvolutionData withLimits(@NotNull List<Limit> limits) {
        return new EvolutionData(metric, element, points, limits, leftOut);
    }

    /**
     * What the chart follows: the value of the element of the selected row, or the total or the mean of the column,
     * as its footer gives them.
     */
    public enum Series {
        ELEMENT, TOTAL, MEAN
    }

    /**
     * The values of one run; null where the run has none.
     *
     * @param moment  when the run was made
     * @param label   the date of the run, as it is shown
     * @param current whether it is the run the results show
     * @param total   the total of the column, for a metric that has one ({@link MetricsResult#hasTotal})
     * @param mean    the mean of the column, for a metric that has one ({@link MetricsResult#hasAverage})
     * @param value   the value of the element of the selected row
     */
    public record Point(@NotNull Instant moment, @NotNull String label, boolean current, @Nullable Double total,
                        @Nullable Double mean, @Nullable Double value) {

        public @Nullable Double of(@NotNull Series series) {
            return switch (series) {
                case ELEMENT -> value;
                case TOTAL -> total;
                case MEAN -> mean;
            };
        }
    }

    /**
     * @return the series with at least one value, in the order of {@link Series}: the element first
     */
    public @NotNull List<Series> series() {
        return Stream.of(Series.values())
                .filter(series -> points.stream().anyMatch(point -> point.of(series) != null))
                .toList();
    }

    public boolean isRatio() {
        return metric.getAggregation() == Aggregation.RATIO;
    }
}
