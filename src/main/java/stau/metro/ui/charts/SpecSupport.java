package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.thresholds.Limit;
import stau.metro.ui.ChartColors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/**
 * Building blocks of the lets-plot specs: mutable maps and lists, the plot with the IDE theme, scales with our own
 * ticks, threshold lines and count labels.
 */
final class SpecSupport {

    // In the units of lets-plot, some 2.2 pixels each: the size of the text of the axes
    static final double COUNT_TEXT_SIZE = 5.5;
    static final double LIMIT_TEXT_SIZE = 5.5;
    private static final int Y_TICKS = 5;
    private static final double RIGHT_SIDE = 0.7;
    private static final double LABEL_GAP = 0.01;
    private static final double RANGE_MARGIN = 0.05;
    // Share of the range a character of a threshold label takes, for a plot about 400 px wide: an estimate on the
    // narrow side, so that a label is taken to reach every line it could reach in a small window
    static final double CHARACTER_SHARE = 0.02;
    // How far above the labels a line that goes on over them starts, in rows of labels: it would touch the text
    private static final double LINE_GAP = 0.4;

    private SpecSupport() {
    }

    static @NotNull Map<String, Object> map(@NotNull Object... keyValues) {
        final Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }

    static @NotNull List<Object> list(@NotNull Object... values) {
        return new ArrayList<>(Arrays.asList(values));
    }

    static @NotNull List<Object> copy(@NotNull Collection<?> values) {
        return new ArrayList<>(values);
    }

    static @NotNull Map<String, Object> plot(@NotNull List<Object> layers, @NotNull List<Object> scales) {
        return map("kind", "plot", "layers", layers, "scales", scales, "theme", ChartTheme.letsPlotTheme());
    }

    /**
     * @return a scale with our round ticks and labels (lets-plot needs Double breaks)
     */
    static @NotNull Map<String, Object> scale(@NotNull String aesthetic, @NotNull String name,
                                              @NotNull AxisTicks.Ticks ticks) {
        return map("aesthetic", aesthetic, "name", name, "breaks", copy(ticks.values()),
                "labels", copy(ticks.labels()));
    }

    /**
     * @return the y scale of the counts: our ticks from 0 to {@code upper}, with no expansion
     */
    static @NotNull Map<String, Object> countScale(@NotNull String name, double upper) {
        final Map<String, Object> scale = scale("y", name, AxisTicks.of(0, upper, Y_TICKS, true, false));
        scale.put("limits", list(0.0, upper));
        scale.put("expand", list(0.0, 0.0));
        return scale;
    }

    /**
     * @return the tooltips of a layer: the "tip" column, unsplit; a new map every time, as specs do not share them
     */
    static @NotNull Map<String, Object> tipTooltips() {
        return map("lines", list("@tip"), "disable_splitting", true);
    }

    /**
     * @return for each limit a dashed vertical line in its colour, from the axis up to its label, and the label, in
     * rows from the top. A label goes to the right of its line, or to the left on the right side of the plot so that
     * it is not clipped. The rows and the sides are chosen so that no line reaches the height of a label that runs
     * towards it (MTR-7): a line ends at its own row, and the label it would cross sits in a row above. A chart whose
     * labels sit low gives a {@code lineTop}, and each line goes on above the labels, from the top row to it; with
     * {@code NaN} the lines end at their labels. {@code xMin} and {@code xMax} are the range of the data: a limit
     * beyond it, by more than a small margin, gets no line (the axis is not stretched to it) but its label at the edge
     * of the plot, with an arrow towards it
     */
    static @NotNull List<Object> limitLines(@NotNull List<Limit> limits, @NotNull ToDoubleFunction<Limit> position,
                                            @NotNull Function<Limit, String> label, double xMin, double xMax,
                                            double labelTop, double labelStep, double lineTop) {
        final double range = xMax - xMin;
        final double gap = range * LABEL_GAP;
        final double margin = range * RANGE_MARGIN;
        final List<LimitLabel> labels = new ArrayList<>();
        for (Limit limit : limits.stream().sorted(Comparator.comparing(Limit::level)).toList()) {
            final double at = position.applyAsDouble(limit);
            final boolean beyondRight = at > xMax + margin;
            final boolean beyondLeft = at < xMin - margin;
            final double x = beyondRight ? xMax : beyondLeft ? xMin : at;
            final String text = beyondRight ? MetroBundle.message("charts.limit.beyond.right", label.apply(limit))
                    : beyondLeft ? MetroBundle.message("charts.limit.beyond.left", label.apply(limit))
                    : label.apply(limit);
            labels.add(new LimitLabel(x, text, ChartColors.hex(ChartColors.limit(limit)),
                    !beyondRight && !beyondLeft,
                    x <= xMin + RIGHT_SIDE * range, x >= xMax - RIGHT_SIDE * range,
                    gap + text.length() * CHARACTER_SHARE * range));
        }
        final Placement placement = Placement.best(labels);
        final List<Object> layers = list();
        for (int row = 0; row < labels.size(); row++) {
            final int index = placement.order()[row];
            final LimitLabel limitLabel = labels.get(index);
            final boolean towardsRight = placement.towardsRight()[index];
            final double y = labelTop - row * labelStep;
            if (limitLabel.line()) {
                layers.add(line(limitLabel, 0.0, y));
                if (lineTop > labelTop) {
                    layers.add(line(limitLabel, row == 0 ? labelTop : labelTop + LINE_GAP * labelStep, lineTop));
                }
            }
            layers.add(map("geom", "text", "x", limitLabel.x(), "y", y, "label", limitLabel.text(),
                    "hjust", towardsRight ? "left" : "right", "vjust", "top", "nudge_x", towardsRight ? gap : -gap,
                    "color", limitLabel.color(), "size", LIMIT_TEXT_SIZE, "family", ChartTheme.fontFamily(),
                    "tooltips", "none"));
        }
        return layers;
    }

    private static @NotNull Map<String, Object> line(@NotNull LimitLabel label, double from, double to) {
        return map("geom", "segment", "x", label.x(), "y", from, "xend", label.x(), "yend", to, "linetype", "dashed",
                "color", label.color(), "size", 1.0, "tooltips", "none");
    }

    /**
     * A threshold label before it is placed: where it is anchored, whether it has a line, on which sides of its line
     * it has room (to the right unless it is in the right part of the plot, and the mirror) and how far from its line
     * it can reach, in units of the axis
     */
    record LimitLabel(double x, @NotNull String text, @NotNull String color, boolean line, boolean roomRight,
                      boolean roomLeft, double reach) {

        boolean prefersRight() {
            return roomRight;
        }
    }

    /**
     * The rows (top first) and the sides of the threshold labels. A line goes from the axis up to its own row, so it
     * crosses a label when it is in the same row or above, on the side the label runs towards and within its reach.
     * With up to four
     * limits every order and side is tried: the fewest crossings win, then the fewest labels off their preferred
     * side, then the order of the limits (warnings first).
     *
     * @param order       for each row, the index of its label
     * @param towardsRight for each label, whether it runs to the right of its line
     */
    record Placement(int @NotNull [] order, boolean @NotNull [] towardsRight) {

        static @NotNull Placement best(@NotNull List<LimitLabel> labels) {
            final int n = labels.size();
            Placement best = null;
            int bestCrossings = Integer.MAX_VALUE;
            int bestFlips = Integer.MAX_VALUE;
            for (int[] order : permutations(n)) {
                for (int sides = 0; sides < 1 << n; sides++) {
                    final boolean[] towardsRight = new boolean[n];
                    int flips = 0;
                    boolean possible = true;
                    for (int i = 0; i < n; i++) {
                        final LimitLabel label = labels.get(i);
                        final boolean flipped = (sides & 1 << i) != 0;
                        towardsRight[i] = label.prefersRight() != flipped;
                        possible &= towardsRight[i] ? label.roomRight() : label.roomLeft();
                        flips += flipped ? 1 : 0;
                    }
                    if (!possible) {
                        continue;
                    }
                    final Placement placement = new Placement(order, towardsRight);
                    final int crossings = placement.crossings(labels);
                    if (crossings < bestCrossings || crossings == bestCrossings && flips < bestFlips) {
                        best = placement;
                        bestCrossings = crossings;
                        bestFlips = flips;
                    }
                }
            }
            return best;
        }

        int crossings(@NotNull List<LimitLabel> labels) {
            final int[] row = new int[order.length];
            for (int r = 0; r < order.length; r++) {
                row[order[r]] = r;
            }
            int crossings = 0;
            for (int i = 0; i < labels.size(); i++) {
                for (int j = 0; j < labels.size(); j++) {
                    final LimitLabel label = labels.get(i);
                    final double ahead = towardsRight[i] ? labels.get(j).x() - label.x() : label.x() - labels.get(j).x();
                    if (j != i && labels.get(j).line() && row[j] <= row[i] && ahead > 0 && ahead <= label.reach()) {
                        crossings++;
                    }
                }
            }
            return crossings;
        }

        // In lexicographic order, so that the identity, the order of the limits, comes first and wins the ties
        private static @NotNull List<int[]> permutations(int n) {
            final List<int[]> result = new ArrayList<>();
            permute(new int[n], new boolean[n], 0, result);
            return result;
        }

        private static void permute(int[] current, boolean[] used, int position, List<int[]> result) {
            if (position == current.length) {
                result.add(current.clone());
                return;
            }
            for (int i = 0; i < current.length; i++) {
                if (!used[i]) {
                    used[i] = true;
                    current[position] = i;
                    permute(current, used, position + 1, result);
                    used[i] = false;
                }
            }
        }
    }

    /**
     * @param data columns x, y and label: one label above each bar
     */
    static @NotNull Map<String, Object> counts(@NotNull Map<String, Object> data, double nudgeY) {
        return map("geom", "text", "data", data, "mapping", map("x", "x", "y", "y", "label", "label"),
                "vjust", "bottom", "nudge_y", nudgeY, "size", COUNT_TEXT_SIZE, "color", ChartTheme.foreground(),
                "family", ChartTheme.fontFamily(), "tooltips", "none");
    }

    /**
     * @return the labels of {@link #counts} with the background of the chart, which hides what is under the text
     */
    static @NotNull Map<String, Object> countsOnBackground(@NotNull Map<String, Object> data, double nudgeY) {
        final Map<String, Object> labels = counts(data, nudgeY);
        labels.putAll(map("geom", "label", "fill", ChartTheme.background(), "label_size", 0.0, "label_r", 0.0,
                "label_padding", 0.1));
        return labels;
    }
}
