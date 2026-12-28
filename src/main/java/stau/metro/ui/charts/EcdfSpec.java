package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.profile.Side;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.ui.results.ChartData;

import java.util.List;
import java.util.Map;

import static stau.metro.ui.charts.SpecSupport.*;

/**
 * Cumulative distribution as steps, with the percentage on the left of each threshold.
 */
final class EcdfSpec {

    private static final double LABEL_TOP = 20;
    private static final double LABEL_STEP = 8;
    private static final double LABEL_BOTTOM = 10;
    private static final int X_TICKS = 8;
    private static final List<Double> PERCENT_BREAKS = List.of(0.0, 25.0, 50.0, 75.0, 100.0);

    private EcdfSpec() {
    }

    static @NotNull Map<String, Object> build(@NotNull ChartData data, @NotNull Ecdf ecdf) {
        return build(data, ecdf, ValueScale.LINEAR);
    }

    /**
     * @param data       the data as they are, which give the texts
     * @param ecdf       the distribution of the data on the scale ({@link ValueScale#apply(ChartData)}): its values are
     *                   positions
     * @param valueScale the scale of the axis
     */
    static @NotNull Map<String, Object> build(@NotNull ChartData data, @NotNull Ecdf ecdf,
                                              @NotNull ValueScale valueScale) {
        final boolean percent = data.isRatio();
        final List<Object> x = list();
        final List<Object> y = list();
        final List<Object> tip = list();
        final boolean integral = Binning.isIntegral(data);
        boolean first = true;
        for (Ecdf.Point point : ecdf.points()) {
            final double value = valueScale.value(point.value());
            // a whole value comes back from its position with floating point noise
            final String pointTip = MetroBundle.message("charts.cumulative.tip",
                    share(point.percent()),
                    ChartTexts.value(data.metric(), integral ? Math.rint(value) : value));
            if (first) {
                // A single starting point at 0% so the step rises from 0 instead of a zero-length path.
                x.add(point.value());
                y.add(0.0);
                tip.add(pointTip);
                first = false;
            }
            x.add(point.value());
            y.add(point.percent());
            tip.add(pointTip);
        }
        // The axis follows the data: a limit far from it is shown at the edge, not by stretching the axis
        final double min = ecdf.quantile(0);
        final double max = ecdf.max();
        // A constant series (every value equal, no limit elsewhere) gets a range one unit wide: one tick would hide
        // the axis
        final boolean constant = !(max > min);
        final double xMax = constant ? min + 1 : max;
        final List<Object> layers = list(map("geom", "step", "direction", "hv",
                "data", map("x", x, "y", y, "tip", tip),
                "mapping", map("x", "x", "y", "y"),
                "color", ChartTheme.zoneHex(Severity.OK), "size", 1.2,
                "tooltips", tipTooltips()));
        // The labels hang below their y: the lowest must stay above the axis, whatever the number of limits
        final double labelTop = Math.max(LABEL_TOP, (data.limits().size() - 1) * LABEL_STEP + LABEL_BOTTOM);
        layers.addAll(limitLines(data.limits(), limit -> valueScale.position(limit.value()),
                limit -> label(ecdf, valueScale.apply(limit), limit, percent), min, xMax, labelTop, LABEL_STEP, 100));
        final List<Object> percentLabels = list();
        for (double value : PERCENT_BREAKS) {
            percentLabels.add(NumberTexts.format(value / 100, true));
        }
        final Map<String, Object> yScale = map("aesthetic", "y",
                "name", MetroBundle.message("charts.axis.percent",
                        ChartTexts.elements(data.metric().getLevel())),
                "limits", list(0.0, 100.0), "breaks", copy(PERCENT_BREAKS), "labels", percentLabels);
        final Map<String, Object> xScale = scale("x", valueScale.axisTitle(data.metric()),
                valueScale.ticks(min, xMax, X_TICKS, integral, percent));
        if (constant) {
            xScale.put("limits", list(min, xMax)); // lets-plot would otherwise pick its own range around min
        }
        return plot(layers, list(xScale, yScale));
    }

    // the share is counted on the positions, with the limit at its own, and the value is the limit's
    private static String label(Ecdf ecdf, Limit positioned, Limit limit, boolean percent) {
        final String level = ChartTexts.level(limit);
        final String share = share(ecdf.percentLeftOf(positioned));
        final String value = NumberTexts.format(limit.value(), percent, limit.value());
        return limit.side() == Side.ABOVE
                ? MetroBundle.message("charts.cumulative.limit.above", level, share, value)
                : MetroBundle.message("charts.cumulative.limit.below", level, share, value);
    }

    // A percentage of the elements that is not all of them, nor none, does not read as if it were: 99.96 is 99.9%, and
    // 0.04 is 0.1%
    private static String share(double percent) {
        final double shown = percent > 0 && percent < 100 ? Math.clamp(percent, 0.1, 99.9) : percent;
        return NumberTexts.format(shown / 100, true);
    }
}
