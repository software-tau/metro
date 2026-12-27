package stau.metro.ui.charts;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.thresholds.Limit;
import stau.metro.ui.ChartColors;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static stau.metro.ui.charts.SpecSupport.*;

/// The value axis of an evolution, with the thresholds of the values.
///
/// It does not start at 0, as the change of a value is what the chart is for, and two things would be false in it: a
/// change of a few units among hundreds from the bottom to the top, as between the lowest value and the highest, and no
/// change at all, as on an axis that goes on to a threshold far away. So it covers at least a quarter of the highest
/// value, with the values in the middle, and it goes on to a threshold that is no farther from them than what it covers.
/// One that is farther has only its label, at the edge of the chart, with an arrow towards it.
///
/// @param lower where the ticks start
/// @param upper where they end
/// @param lines the thresholds in the axis
/// @param below those under it, the nearest first
/// @param above those over it, the nearest first
record EvolutionAxis(double lower, double upper, @NotNull List<Limit> lines, @NotNull List<Limit> below,
                     @NotNull List<Limit> above) {

    private static final int TICKS = 5;
    private static final double LEAST_SPAN = 0.25;
    // The height of the label of a threshold, as a share of the axis
    private static final double ROW = 0.06;
    private static final double LABEL_GAP = 0.01;
    // The width of a character of a label, as a share of a plot about 500 pixels wide
    private static final double CHARACTER_WIDTH = 0.0125;
    // Where the label of a line may start: 0 is the start of the axis and 1 leaves it at the end
    private static final double[] LABEL_PLACES = {0, 1, 0.25, 0.5, 0.75};

    /// @param min    the lowest value of the series
    /// @param max    the highest one
    /// @param limits the thresholds of the values, none for a series that has none
    static @NotNull EvolutionAxis of(double min, double max, boolean percent, @NotNull List<Limit> limits) {
        final double least = Math.max(Math.abs(min), Math.abs(max)) * LEAST_SPAN;
        final double span = max > min || least > 0 ? Math.max(max - min, least) : percent ? 0.1 : 2;
        double lower = (min + max - span) / 2;
        if (min >= 0) {
            lower = Math.max(0, lower);
        }
        if (percent && max <= 1) {
            lower = Math.max(0, Math.min(lower, 1 - span));
        }
        double upper = lower + span;
        final List<Limit> lines = new ArrayList<>();
        final List<Limit> below = new ArrayList<>();
        final List<Limit> above = new ArrayList<>();
        for (Limit limit : limits) {
            final double value = limit.value();
            if (value < min - span) {
                below.add(limit);
            } else if (value > max + span) {
                above.add(limit);
            } else {
                lines.add(limit);
                lower = Math.min(lower, value);
                upper = Math.max(upper, value);
            }
        }
        below.sort(Comparator.comparingDouble(Limit::value).reversed());
        above.sort(Comparator.comparingDouble(Limit::value));
        return new EvolutionAxis(lower, upper, List.copyOf(lines), List.copyOf(below), List.copyOf(above));
    }

    private double row() {
        return (upper - lower) * ROW;
    }

    // The labels at the edges have their rows, out of the reach of the values, and a line near an edge has room for its own
    private double bottom() {
        final double lowest = lines.stream().mapToDouble(Limit::value).min().orElse(upper);
        return Math.min(lower, lowest - row()) - below.size() * row();
    }

    private double top() {
        final double highest = lines.stream().mapToDouble(Limit::value).max().orElse(lower);
        return Math.max(upper, highest + row()) + above.size() * row();
    }

    @NotNull Map<String, Object> scale(@NotNull @Nls String title, boolean integral, boolean percent) {
        final Map<String, Object> scale =
                SpecSupport.scale("y", title, AxisTicks.of(lower, upper, TICKS, integral, percent));
        scale.put("limits", list(bottom(), top()));
        return scale;
    }

    /// @param x    the positions of the values, in order
    /// @param y    the values
    /// @param from where the horizontal axis starts
    /// @param to   where it ends
    /// @return the lines and the labels of the thresholds, in their colors
    @NotNull List<Object> limitLayers(@NotNull List<Object> x, @NotNull List<Object> y, double from, double to,
                                      @NotNull Function<Limit, String> textOf) {
        final List<Object> layers = list();
        for (Limit limit : lines) {
            layers.add(map("geom", "segment", "x", from, "y", limit.value(), "xend", to, "yend", limit.value(),
                    "linetype", "dashed", "color", ChartColors.hex(ChartColors.limit(limit)), "size", 1.0,
                    "tooltips", "none"));
            layers.add(label(limit, textOf.apply(limit), x, y, from, to));
        }
        for (int i = 0; i < below.size(); i++) {
            final Limit limit = below.get(i);
            layers.add(text(limit, MetroBundle.message("evolution.limit.below", textOf.apply(limit)), from, true,
                    bottom() + (below.size() - 1 - i) * row(), true));
        }
        for (int i = 0; i < above.size(); i++) {
            final Limit limit = above.get(i);
            layers.add(text(limit, MetroBundle.message("evolution.limit.above", textOf.apply(limit)), from, true,
                    top() - (above.size() - 1 - i) * row(), false));
        }
        return layers;
    }

    // Over its line or under it, at the start, at the end or, if the values pass by both, between them: the first
    // place where neither the values nor another threshold pass
    private Map<String, Object> label(Limit limit, String text, List<Object> x, List<Object> y, double from,
                                      double to) {
        final double width = text.length() * CHARACTER_WIDTH * (to - from);
        for (double place : LABEL_PLACES) {
            for (boolean over : new boolean[]{true, false}) {
                final double start = from + place * (to - width - from);
                final double low = over ? limit.value() : limit.value() - row();
                if (isFree(limit, x, y, start, start + width, low, low + row())) {
                    final boolean atEnd = place == 1;
                    return text(limit, text, atEnd ? to : start, !atEnd, limit.value(), over);
                }
            }
        }
        return text(limit, text, from, true, limit.value(), true);
    }

    private boolean isFree(Limit own, List<Object> x, List<Object> y, double start, double end, double low,
                           double high) {
        for (Limit other : lines) {
            if (other != own && other.value() >= low && other.value() <= high) {
                return false;
            }
        }
        for (int i = 0; i < x.size(); i++) {
            final int next = Math.min(i + 1, x.size() - 1);
            final double x0 = (Double) x.get(i);
            final double x1 = (Double) x.get(next);
            if (x1 < start || x0 > end) {
                continue;
            }
            final double a = valueAt(x, y, i, next, Math.max(x0, start));
            final double b = valueAt(x, y, i, next, Math.min(x1, end));
            // with room for the point of a value, and for the ring of the run that the results show
            if (Math.max(a, b) >= low - row() / 2 && Math.min(a, b) <= high + row() / 2) {
                return false;
            }
        }
        return true;
    }

    // The value of the line between two points
    private static double valueAt(List<Object> x, List<Object> y, int first, int second, double at) {
        final double x0 = (Double) x.get(first);
        final double x1 = (Double) x.get(second);
        final double y0 = (Double) y.get(first);
        return x1 > x0 ? y0 + ((Double) y.get(second) - y0) * (at - x0) / (x1 - x0) : y0;
    }

    private Map<String, Object> text(Limit limit, String text, double x, boolean towardsRight, double y,
                                     boolean over) {
        final double gap = (upper - lower) * LABEL_GAP;
        return map("geom", "text", "x", x, "y", y, "label", text, "hjust", towardsRight ? "left" : "right",
                "vjust", over ? "bottom" : "top", "nudge_y", over ? gap : -gap,
                "color", ChartColors.hex(ChartColors.limit(limit)), "size", LIMIT_TEXT_SIZE,
                "family", ChartTheme.fontFamily(), "tooltips", "none");
    }
}
