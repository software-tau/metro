package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;

import java.util.List;

/**
 * What the results give to the charts dialog: the metrics of the table it can show, and the data of each, taken when
 * the dialog asks for them but from the results the table showed when the dialog opened, so that every metric of the
 * dialog is of the same moment ({@link ChartsProvider}).
 */
public interface ChartSource {

    /**
     * @return the metrics with charts, in the order of the columns of the table; the dialog lets the user switch
     * between them
     */
    @NotNull List<Metric> metrics();

    /**
     * @return the metric to show first: the one of the column the dialog was opened from
     */
    @NotNull Metric initial();

    /**
     * @param metric one of {@link #metrics()}
     * @return the data of its column; the same object when asked again
     */
    @NotNull ChartData data(@NotNull Metric metric);

    /**
     * @return a source with the one metric of the data
     */
    static @NotNull ChartSource of(@NotNull ChartData data) {
        return new ChartSource() {
            @Override
            public @NotNull List<Metric> metrics() {
                return List.of(data.metric());
            }

            @Override
            public @NotNull Metric initial() {
                return data.metric();
            }

            @Override
            public @NotNull ChartData data(@NotNull Metric metric) {
                return data;
            }
        };
    }
}
