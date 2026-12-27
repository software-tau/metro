package stau.metro.ui.results;

import com.intellij.openapi.progress.ProgressManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.run.LeftOut;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.RunHistory;
import stau.metro.run.SnapshotFile;
import stau.metro.run.TimeStamp;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Works out the evolution of a column ({@link EvolutionData}) from the runs of the history with the scope and the
 * profile of the run shown, measured in the same way ({@link LeftOut#between}), and that run, which the history may
 * not have (saving off, or not saved yet). Off the EDT: it reads the files of the history one at a time, and of each only the column
 * ({@link SnapshotFile#readColumnOfAny}).
 */
final class EvolutionCollector {

    private EvolutionCollector() {
    }

    /**
     * @param current the run the results show
     * @param element the key of the element of the selected row, or null
     */
    static @NotNull EvolutionData collect(@NotNull RunHistory history, @NotNull MetricsRun current,
                                          @NotNull Metric metric, @Nullable String element) {
        final List<EvolutionData.Point> points = new ArrayList<>();
        // the runs of part of the project may name the element in more than one way, as the acceptances change
        final List<String> keys =
                element == null ? List.of() : current.possibleKeys(metric.getLevel(), element);
        final Map<LeftOut, Integer> leftOut = new EnumMap<>(LeftOut.class);
        final boolean whole = !current.getPartialMetrics().contains(metric);
        for (RunHistory.SavedRun saved : history.seriesOf(current)) {
            ProgressManager.checkCanceled();
            final RunHistory.Entry entry = saved.entry();
            // the run shown is taken as it is, with the metrics its profile still has
            if (RunHistory.isEntryOf(entry, current)) {
                continue;
            }
            final LeftOut why = LeftOut.between(current, saved.header());
            if (why != null) {
                leftOut.merge(why, 1, Integer::sum);
                continue;
            }
            final SnapshotFile.Column column = SnapshotFile.readColumnOfAny(entry.file(), metric, keys);
            if (column == null) {
                leftOut.merge(LeftOut.UNREADABLE, 1, Integer::sum);
            } else if (column.whole() != whole) {
                leftOut.merge(LeftOut.OTHER_METRICS, 1, Integer::sum);
            } else {
                points.add(new EvolutionData.Point(entry.moment(), column.timestamp().toDisplayString(), false,
                        column.total(), column.average(), column.value()));
            }
        }
        final TimeStamp timestamp = current.getTimestamp();
        if (timestamp != null) {
            points.add(point(current, RunHistory.momentOf(timestamp), true, metric, element));
        }
        points.sort(Comparator.comparing(EvolutionData.Point::moment));
        return new EvolutionData(metric, element, points, List.of(), leftOut);
    }

    /**
     * @return the total and the mean of the column in the run, as the footer of the table gives them, and the value
     * of the element
     */
    static @NotNull EvolutionData.Point point(@NotNull MetricsRun run, @NotNull Instant moment, boolean current,
                                              @NotNull Metric metric, @Nullable String element) {
        final MetricsResult results = run.getResults(metric.getLevel());
        final TimeStamp timestamp = run.getTimestamp();
        return new EvolutionData.Point(moment, timestamp == null ? "" : timestamp.toDisplayString(), current,
                results.getTotalForMetric(metric), results.getAverageForMetric(metric),
                element == null ? null : results.getValueForMetric(metric, element));
    }
}
