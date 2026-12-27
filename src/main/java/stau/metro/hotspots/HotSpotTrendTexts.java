package stau.metro.hotspots;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.run.MeasurementTexts;
import stau.metro.run.TimeStamp;

import java.util.ArrayList;
import java.util.List;

/// Texts of the hot spots of the last runs, in the Summary and in Evolution...
public final class HotSpotTrendTexts {

    private HotSpotTrendTexts() {
    }

    /// The difference with the run before, "12 fewer than 25 Dec": with its day, or its time when both are of one day.
    ///
    /// @param trend one that is comparable ([HotSpotTrend#isComparable])
    public static @NotNull @Nls String difference(@NotNull HotSpotTrend trend) {
        final HotSpotTrend.Point current = trend.current();
        final HotSpotTrend.Point previous = trend.previous();
        if (current == null || previous == null) {
            throw new IllegalArgumentException("Nothing to compare with");
        }
        final String before = when(previous.timestamp(), current.timestamp());
        final int difference = trend.difference();
        if (difference == 0) {
            return MetroBundle.message("summary.trend.same", before);
        }
        return MetroBundle.message(difference < 0 ? "summary.trend.fewer" : "summary.trend.more",
                NumberTexts.formatCount(Math.abs(difference)), before);
    }

    private static @Nls String when(TimeStamp previous, TimeStamp current) {
        return previous.isSameDayAs(current)
                ? MetroBundle.message("summary.trend.at.time", previous.toTimeString(current))
                : MetroBundle.message("summary.trend.on.day", previous.toShortDayString(current));
    }

    /// How many runs there are, between which counts they go, and which runs are left out: what the drawing alone, that
    /// has no axis, does not say.
    public static @NotNull List<@NotNull String> explanation(@NotNull HotSpotTrend trend) {
        final int lowest = trend.points().stream().mapToInt(HotSpotTrend.Point::total).min().orElse(0);
        final int highest = trend.points().stream().mapToInt(HotSpotTrend.Point::total).max().orElse(0);
        final String runs = NumberTexts.formatCount(trend.points().size());
        final List<String> lines = new ArrayList<>();
        lines.add(lowest == highest
                ? MetroBundle.message("summary.trend.runs.same", runs, NumberTexts.formatCount(lowest))
                : MetroBundle.message("summary.trend.runs", runs, NumberTexts.formatCount(lowest),
                NumberTexts.formatCount(highest)));
        lines.add(MetroBundle.message("summary.trend.judged"));
        addLeftOut(lines, trend);
        return lines;
    }

    /// Why the Summary has no difference to show when no earlier run can be compared, which runs those are and when
    /// there will be one again.
    ///
    /// @param trend one of a run whose earlier ones are all left out ([HotSpotTrend#hasOnlyRunsLeftOut])
    public static @NotNull List<@NotNull String> notComparable(@NotNull HotSpotTrend trend) {
        final List<String> lines = new ArrayList<>();
        addLeftOut(lines, trend);
        lines.add(MetroBundle.message("summary.trend.not-comparable.hint"));
        return lines;
    }

    private static void addLeftOut(List<String> lines, HotSpotTrend trend) {
        final String leftOut = MeasurementTexts.ofLeftOut(trend.leftOut());
        if (leftOut != null) {
            lines.add(leftOut);
        }
    }
}
