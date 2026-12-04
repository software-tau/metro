package stau.metro.run;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/// What reading a snapshot file ([SnapshotFile#read]) gave: the run, or why there is none, and a report of what was
/// left out of it, so that a comparison with the snapshot does not look complete when it is not.
///
/// The metrics that were partial or failed in the run of the snapshot are in the run itself
/// ([MetricsRun#getPartialMetrics], [MetricsRun#getFailedMetrics]); a metric some of whose values could not be read
/// is added to its partial ones.
///
/// @param run                 the run in the file; `null` if the file was not read, see `failure`
/// @param failure             why there is no run; `null` if there is one
/// @param format              the value of the `format` attribute of an unsupported snapshot, as written; `null`
///                            otherwise
/// @param unknownMetrics      the ids of the metrics of the file that this installation does not know, sorted: those
///                            of a newer version, or of a language whose plugin is not enabled
/// @param unidentifiedMetrics how many `METRIC` elements had no id, so that no metric could be told
/// @param discardedValues     how many values of each metric (by id, sorted) were malformed and left out
public record SnapshotReading(@Nullable MetricsRun run, @Nullable Failure failure, @Nullable String format,
                              @NotNull List<String> unknownMetrics, int unidentifiedMetrics,
                              @NotNull Map<String, Integer> discardedValues) {

    /// Why a file gave no run
    public enum Failure {
        /// The file cannot be read, is not XML, or is not a snapshot
        UNREADABLE,
        /// The file is in a format above [SnapshotFile#FORMAT], or its `format` is not a number
        UNSUPPORTED_FORMAT
    }

    public SnapshotReading {
        unknownMetrics = List.copyOf(unknownMetrics);
        discardedValues = Collections.unmodifiableMap(new TreeMap<>(discardedValues));
    }

    static @NotNull SnapshotReading failed(@NotNull Failure failure, @Nullable String format) {
        return new SnapshotReading(null, failure, format, List.of(), 0, Map.of());
    }

    static @NotNull SnapshotReading read(@NotNull MetricsRun run, @NotNull Collection<String> unknownMetrics,
                                         int unidentifiedMetrics, @NotNull Map<String, Integer> discardedValues) {
        return new SnapshotReading(run, null, null, List.copyOf(new TreeSet<>(unknownMetrics)), unidentifiedMetrics,
                discardedValues);
    }

    /// Whether the run was read.
    public boolean isRead() {
        return run != null;
    }

    /// Whether the run was read with nothing left out.
    public boolean isComplete() {
        return run != null && unknownMetrics.isEmpty() && unidentifiedMetrics == 0 && discardedValues.isEmpty();
    }

    /// How many values were left out, over all the metrics.
    public int discardedValueCount() {
        return discardedValues.values().stream().mapToInt(Integer::intValue).sum();
    }
}
