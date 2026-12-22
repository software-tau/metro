package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.thresholds.Severity;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartElement;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static stau.metro.ui.charts.SpecSupport.*;

/**
 * Stacked histogram of the distribution tab, with one dashed line per threshold.
 */
final class HistogramSpec {

    private static final List<Severity> STACK = List.of(Severity.OK, Severity.WARNING, Severity.ERROR, Severity.NONE);
    private static final double HEADROOM = 1.2;
    private static final double LABEL_TOP = 1.18;
    private static final double LABEL_STEP = 0.08;
    // The small histogram of the threshold editor is about 120 px of plot for the same size of text, some 18 px a row:
    // its labels start at this share of the height of the plot and take this share each, and the bars end under them
    private static final double COMPACT_LABEL_TOP = 0.98;
    private static final double COMPACT_LABEL_STEP = 0.15;
    private static final double COUNT_GAP = 0.01;
    private static final int X_TICKS = 8;

    private HistogramSpec() {
    }

    static @NotNull Map<String, Object> build(@NotNull ChartData data, @NotNull Binning.Result bins) {
        return build(data, bins, ValueScale.LINEAR, false);
    }

    static @NotNull Map<String, Object> build(@NotNull ChartData data, @NotNull Binning.Result bins,
                                              boolean compact) {
        return build(data, bins, ValueScale.LINEAR, compact);
    }

    static @NotNull Map<String, Object> build(@NotNull ChartData data, @NotNull Binning.Result bins,
                                              @NotNull ValueScale valueScale) {
        return build(data, bins, valueScale, false);
    }

    /**
     * @param data  the data as they are, which give the texts
     * @param bins  the bars of the data on the scale ({@link ValueScale#apply(ChartData)}): their edges are positions
     * @param valueScale the scale of the axis
     * @param compact the small histogram of the threshold editor: no count above each bar and no legend, which the
     *                editor tells in its own words
     */
    static @NotNull Map<String, Object> build(@NotNull ChartData data, @NotNull Binning.Result bins,
                                              @NotNull ValueScale valueScale, boolean compact) {
        final boolean percent = data.isRatio();
        final List<Object> xmin = list();
        final List<Object> xmax = list();
        final List<Object> ymin = list();
        final List<Object> ymax = list();
        final List<Object> zone = list();
        final List<Object> tip = list();
        final List<Object> countX = list();
        final List<Object> countY = list();
        final List<Object> countLabel = list();
        double top = 1;
        final RangeLabels labels = new RangeLabels(data, bins, valueScale);
        for (Binning.Bin bin : bins.bins()) {
            double base = 0;
            for (Severity severity : STACK) {
                final int count = bin.count(severity);
                if (count == 0) {
                    continue;
                }
                xmin.add(bin.lower());
                xmax.add(bin.upper());
                ymin.add(base);
                ymax.add(base + count);
                zone.add(severity.name());
                tip.add(tip(labels.label(bin), severity, count, bin.total()));
                base += count;
            }
            if (bin.total() > 0) {
                countX.add((bin.lower() + bin.upper()) / 2);
                countY.add((double) bin.total());
                countLabel.add(NumberTexts.formatCount(bin.total()));
            }
            top = Math.max(top, bin.total());
        }
        final List<Object> layers = list(
                map("geom", "rect",
                        "data", map("xmin", xmin, "xmax", xmax, "ymin", ymin, "ymax", ymax, "zone", zone, "tip", tip),
                        "mapping", map("xmin", "xmin", "xmax", "xmax", "ymin", "ymin", "ymax", "ymax", "fill", "zone"),
                        "color", ChartTheme.background(), "size", 0.5,
                        "tooltips", tipTooltips()));
        if (!compact) {
            layers.add(counts(map("x", countX, "y", countY, "label", countLabel), top * COUNT_GAP));
        }
        // The axis follows the data: a limit far from it is shown at the edge, not by stretching the axis
        final double xMin = bins.min();
        final double xMax = bins.max();
        // The rows of the labels are a share of the count axis. In the big chart the share that suits its height; in
        // the small one a row would be half the height of its text, with the labels one over another (MTR-106), so
        // the axis is stretched until the rows are as tall as the text, above the tallest bar
        final double height = compact ? compactHeight(top, data.limits().size()) : top * HEADROOM;
        final double labelTop = compact ? height * COMPACT_LABEL_TOP : top * LABEL_TOP;
        final double labelStep = compact ? height * COMPACT_LABEL_STEP : top * LABEL_STEP;
        layers.addAll(limitLines(data.limits(), limit -> Binning.linePosition(valueScale.apply(limit), bins),
                limit -> ChartTexts.limit(limit, percent), xMin, xMax, labelTop, labelStep, Double.NaN));
        return plot(layers, list(
                scale("x", valueScale.axisTitle(data.metric()),
                        valueScale.ticks(xMin, xMax, X_TICKS, Binning.isIntegral(data), percent)),
                countScale(ChartTexts.elements(data.metric().getLevel()), height),
                fill(presentZones(data), compact)));
    }

    /**
     * @return the top of the count axis of the small histogram: the tallest bar ends under the last row of labels,
     * with no less room above it than in the big chart
     */
    static double compactHeight(double top, int labels) {
        return Math.max(top * HEADROOM, top / (COMPACT_LABEL_TOP - labels * COMPACT_LABEL_STEP));
    }

    private static Set<Severity> presentZones(ChartData data) {
        final Set<Severity> present = EnumSet.noneOf(Severity.class);
        if (data.hasThresholds()) {
            for (ChartElement element : data.valued()) {
                present.add(element.currentZone());
            }
        }
        present.retainAll(ZoneCounts.ZONES);
        return present;
    }

    // The colours stay those of the three zones; only the legend (breaks and labels) is limited to the present ones.
    private static Map<String, Object> fill(Set<Severity> present, boolean compact) {
        if (present.isEmpty()) {
            return map("aesthetic", "fill", "name", "", "values", list(ChartTheme.zoneHex(Severity.NONE)),
                    "limits", list(Severity.NONE.name()), "guide", "none");
        }
        final List<Object> values = list();
        final List<Object> limits = list();
        final List<Object> breaks = list();
        final List<Object> labels = list();
        for (Severity severity : ZoneCounts.ZONES) {
            values.add(ChartTheme.zoneHex(severity));
            limits.add(severity.name());
            if (present.contains(severity)) {
                breaks.add(severity.name());
                labels.add(ChartTexts.zone(severity));
            }
        }
        final Map<String, Object> scale = map("aesthetic", "fill", "name", "", "values", values, "limits", limits,
                "breaks", breaks, "labels", labels);
        if (compact) {
            scale.put("guide", "none");
        }
        return scale;
    }

    private static String tip(String range, Severity zone, int count, int binTotal) {
        final String total = NumberTexts.formatCount(binTotal);
        return zone == Severity.NONE
                ? MetroBundle.message("charts.histogram.tip", range, total)
                : MetroBundle.message("charts.histogram.tip.zone", range, total, ChartTexts.zone(zone),
                NumberTexts.formatCount(count));
    }

    /**
     * The range each bar shows. The bars keep their edges, which are those of the counting; the text trims the first
     * and the last to the real minimum and maximum (0 and the greater of 100 % and the data maximum for a ratio), and with whole numbers starts each range
     * after the edge that closes the previous one: "6–10", "11–15".
     */
    private static final class RangeLabels {

        private final Binning.Result bins;
        private final boolean percent;
        private final boolean closedAbove;
        private final double min;
        private final double max;
        private final ValueScale valueScale;

        RangeLabels(ChartData data, Binning.Result bins, ValueScale valueScale) {
            this.bins = bins;
            this.valueScale = valueScale;
            percent = data.isRatio();
            closedAbove = Binning.closedAbove(data.limits());
            min = percent ? 0 : data.valued().stream().mapToDouble(ChartElement::current).min().orElse(0);
            final double dataMax = data.valued().stream().mapToDouble(ChartElement::current).max().orElse(0);
            max = percent ? Math.max(1, dataMax) : dataMax;
        }

        String label(Binning.Bin bin) {
            if (valueScale.isLog()) {
                return logLabel(bin);
            }
            final double width = bin.upper() - bin.lower();
            if (bins.unitBins()) {
                return NumberTexts.format((bin.lower() + bin.upper()) / 2, percent);
            }
            double lower = bin.lower();
            double upper = bin.upper();
            if (bins.integral() && Binning.isWhole(lower) && Binning.isWhole(upper)) {
                if (closedAbove) {
                    lower++;
                } else {
                    upper--;
                }
            }
            if (bin == bins.bins().get(0)) {
                lower = Math.max(lower, min);
            }
            if (bin == bins.bins().get(bins.bins().size() - 1)) {
                upper = Math.min(upper, max);
            }
            return lower >= upper
                    ? NumberTexts.format(lower, percent, width)
                    : NumberTexts.format(lower, percent, width) + "–" + NumberTexts.format(upper, percent, width);
        }

        // The edges are positions of the axis: the range is of the values, from the real minimum to the maximum
        private String logLabel(Binning.Bin bin) {
            double lower = valueScale.value(bin.lower());
            double upper = valueScale.value(bin.upper());
            if (bin == bins.bins().get(0)) {
                lower = Math.max(lower, min);
            }
            if (bin == bins.bins().get(bins.bins().size() - 1)) {
                upper = Math.min(upper, max);
            }
            lower = Math.max(lower, 0);
            return lower >= upper
                    ? NumberTexts.format(lower, false)
                    : NumberTexts.format(lower, false) + "–" + NumberTexts.format(upper, false);
        }
    }
}
