package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.thresholds.Limit;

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

    static final int COUNT_TEXT_SIZE = 7;
    static final int LIMIT_TEXT_SIZE = 8;
    private static final int Y_TICKS = 5;
    private static final double RIGHT_SIDE = 0.7;
    private static final double LABEL_GAP = 0.01;
    private static final double RANGE_MARGIN = 0.05;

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
     * @return for each limit, warnings first, a dashed vertical line in its colour and its label near the top; labels
     * of lines on the right side of the plot go to the left of the line so that they are not clipped. {@code xMin} and
     * {@code xMax} are the range of the data: a limit beyond it, by more than a small margin, gets no line (the axis
     * is not stretched to it) but its label at the edge of the plot, with an arrow towards it
     */
    static @NotNull List<Object> limitLines(@NotNull List<Limit> limits, @NotNull ToDoubleFunction<Limit> position,
                                            @NotNull Function<Limit, String> label, double xMin, double xMax,
                                            double labelTop, double labelStep) {
        final List<Object> layers = list();
        final double gap = (xMax - xMin) * LABEL_GAP;
        final List<Limit> ordered = limits.stream().sorted(Comparator.comparing(Limit::level)).toList();
        for (int i = 0; i < ordered.size(); i++) {
            final Limit limit = ordered.get(i);
            final double at = position.applyAsDouble(limit);
            final double margin = (xMax - xMin) * RANGE_MARGIN;
            final boolean beyondRight = at > xMax + margin;
            final boolean beyondLeft = at < xMin - margin;
            final boolean beyond = beyondRight || beyondLeft;
            final double x = beyondRight ? xMax : beyondLeft ? xMin : at;
            final String text = beyondRight ? MetroBundle.message("charts.limit.beyond.right", label.apply(limit))
                    : beyondLeft ? MetroBundle.message("charts.limit.beyond.left", label.apply(limit))
                    : label.apply(limit);
            final String color = ChartTheme.hex(ChartTheme.limitColor(limit));
            final boolean right = x > xMin + RIGHT_SIDE * (xMax - xMin);
            if (!beyond) {
                layers.add(map("geom", "vline", "xintercept", x, "linetype", "dashed", "color", color, "size", 1.0,
                        "tooltips", "none"));
            }
            layers.add(map("geom", "text", "x", x, "y", labelTop - i * labelStep, "label", text,
                    "hjust", right ? "right" : "left", "vjust", "top", "nudge_x", right ? -gap : gap,
                    "color", color, "size", LIMIT_TEXT_SIZE, "family", ChartTheme.fontFamily(), "tooltips", "none"));
        }
        return layers;
    }

    /**
     * @param data columns x, y and label: one label above each bar
     */
    static @NotNull Map<String, Object> counts(@NotNull Map<String, Object> data, double nudgeY) {
        return map("geom", "text", "data", data, "mapping", map("x", "x", "y", "y", "label", "label"),
                "vjust", "bottom", "nudge_y", nudgeY, "size", COUNT_TEXT_SIZE, "color", ChartTheme.foreground(),
                "family", ChartTheme.fontFamily(), "tooltips", "none");
    }
}
