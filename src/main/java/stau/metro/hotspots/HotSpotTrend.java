package stau.metro.hotspots;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.run.LeftOut;
import stau.metro.run.TimeStamp;

import java.util.List;
import java.util.Map;

/// How many hot spots the last runs of a scope and a profile have, all of them judged in the same way, up to the run
/// that the results show: what the Summary draws beside its count, and Evolution... in a chart.
///
/// @param points  one per run that can be compared, oldest first; the last one is the run shown, with the hot spots
///                that the Summary counts
/// @param leftOut how many runs of the history cannot be compared with the run shown, by why; without zeros
public record HotSpotTrend(@NotNull List<Point> points, @NotNull Map<LeftOut, Integer> leftOut) {

    public HotSpotTrend {
        points = List.copyOf(points);
        leftOut = Map.copyOf(leftOut);
    }

    /// The hot spots of a run.
    ///
    /// @param current whether it is the run that the results show
    /// @param total   its hot spots
    /// @param errors  those with a value beyond an error threshold; the others are only beyond a warning one
    public record Point(@NotNull TimeStamp timestamp, boolean current, int total, int errors) {

        public int warnings() {
            return total - errors;
        }
    }

    /// @return whether there is a run to compare the run shown with
    public boolean isComparable() {
        return points.size() >= 2;
    }

    /// @return whether there are earlier runs and none can be compared with the run shown, as after an update of the
    ///         plugin or a change of the list of excluded code
    public boolean hasOnlyRunsLeftOut() {
        return points.size() == 1 && leftOut.keySet().stream().anyMatch(why -> why != LeftOut.LATER);
    }

    /// @return the run shown; null when it has no date, and so no place among the others
    public @Nullable Point current() {
        return points.isEmpty() ? null : points.get(points.size() - 1);
    }

    /// @return the run that can be compared before the one shown, null without any
    public @Nullable Point previous() {
        return isComparable() ? points.get(points.size() - 2) : null;
    }

    /// @return how many hot spots the run shown has more than the one before it; negative when it has fewer
    public int difference() {
        final Point current = current();
        final Point previous = previous();
        return current == null || previous == null ? 0 : current.total() - previous.total();
    }
}
