package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartElement;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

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
    // The least that is drawn of a zone, as a share of the height of the plot: some three pixels in each chart
    private static final double LEAST_HEIGHT = 0.01;
    private static final double COMPACT_LEAST_HEIGHT = 0.025;
    private static final double COUNT_GAP = 0.01;
    // What is left free at each side of a bar, as a share of the value axis: about a pixel. The bars have no outline to
    // be told apart by, as it would be drawn over the ones of a few elements
    private static final double SIDE_GAP = 0.001;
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
        final double top = Math.max(1, bins.bins().stream().mapToInt(Binning.Bin::total).max().orElse(0));
        // The rows of the labels are a share of the count axis. In the big chart the share that suits its height; in
        // the small one a row would be half the height of its text, with the labels one over another (MTR-106), so
        // the axis is stretched until the rows are as tall as the text, above the tallest bar
        final double height = compact ? compactHeight(top, data.limits().size()) : top * HEADROOM;
        final double least = height * (compact ? COMPACT_LEAST_HEIGHT : LEAST_HEIGHT);
        final double side = (bins.max() - bins.min()) * SIDE_GAP;
        final RangeLabels labels = new RangeLabels(data, bins, valueScale);
        for (Binning.Bin bin : bins.bins()) {
            double base = 0;
            for (Map.Entry<Severity, Double> part : drawnHeights(bin, least).entrySet()) {
                final Severity severity = part.getKey();
                xmin.add(bin.lower() + side);
                xmax.add(bin.upper() - side);
                ymin.add(base);
                ymax.add(base + part.getValue());
                zone.add(severity.name());
                tip.add(tip(labels.label(bin), severity, bin.count(severity), bin.total()));
                base += part.getValue();
            }
        }
        final List<Object> layers = list(
                map("geom", "rect",
                        "data", map("xmin", xmin, "xmax", xmax, "ymin", ymin, "ymax", ymax, "zone", zone, "tip", tip),
                        "mapping", map("xmin", "xmin", "xmax", "xmax", "ymin", "ymin", "ymax", "ymax", "fill", "zone"),
                        "color", ChartTheme.background(), "size", 0.0,      // the color is for the keys of the legend
                        "tooltips", tipTooltips()));
        // The axis follows the data: a limit far from it is shown at the edge, not by stretching the axis
        final double xMin = bins.min();
        final double xMax = bins.max();
        final double labelTop = compact ? height * COMPACT_LABEL_TOP : top * LABEL_TOP;
        final double labelStep = compact ? height * COMPACT_LABEL_STEP : top * LABEL_STEP;
        final ToDoubleFunction<Limit> linePosition = limit -> Binning.linePosition(valueScale.apply(limit), bins);
        final List<Object> lines = limitLines(data.limits(), linePosition,
                limit -> ChartTexts.limit(limit, percent), xMin, xMax, labelTop, labelStep, Double.NaN);
        if (!compact) {
            // The count that a line goes through is written over it, on the background of the chart
            final List<Binning.Bin> counted = bins.bins().stream().filter(bin -> bin.total() > 0).toList();
            final Map<Boolean, List<Binning.Bin>> crossed = counted.stream().collect(Collectors.partitioningBy(
                    bin -> data.limits().stream().mapToDouble(linePosition)
                            .anyMatch(line -> isOverCount(line, bin, xMax - xMin))));
            layers.add(counts(countsOf(crossed.get(false), least), top * COUNT_GAP));
            layers.addAll(lines);
            if (!crossed.get(true).isEmpty()) {
                layers.add(countsOnBackground(countsOf(crossed.get(true), least), top * COUNT_GAP));
            }
        } else {
            layers.addAll(lines);
        }
        return plot(layers, list(
                scale("x", valueScale.axisTitle(data.metric()),
                        valueScale.ticks(xMin, xMax, X_TICKS, Binning.isIntegral(data), percent)),
                countScale(ChartTexts.elements(data.metric().getLevel()), height),
                fill(presentZones(data), compact)));
    }

    private static boolean isOverCount(double line, Binning.Bin bin, double range) {
        final int characters = NumberTexts.formatCount(bin.total()).length();
        return Math.abs(line - centre(bin)) <= characters * CHARACTER_SHARE * range / 2;
    }

    private static double centre(Binning.Bin bin) {
        return (bin.lower() + bin.upper()) / 2;
    }

    /**
     * The height of the part of each zone in a bar, from the axis up. The bar is as high as its count, but at least what
     * can be seen: among hundreds, one class beyond the error threshold had no pixel. A part too low to be seen takes
     * from the largest one, not from the height of the bar, so that of two bars the higher one has more elements. The
     * number over the bar and its tooltip are the counts.
     *
     * @param least the least height of a bar, and of a part where the bar has room for it
     */
    private static Map<Severity, Double> drawnHeights(Binning.Bin bin, double least) {
        final List<Severity> zones = STACK.stream().filter(severity -> bin.count(severity) > 0).toList();
        if (zones.isEmpty()) {
            return Map.of();
        }
        final Severity largest = zones.stream().max(Comparator.comparingInt(bin::count)).orElseThrow();
        final double total = drawnHeight(bin, least);
        final double leastPart = Math.min(least, total / (zones.size() + 1));
        final Map<Severity, Double> heights = new LinkedHashMap<>();
        double rest = total;
        for (Severity severity : zones) {
            final double part = Math.max(total * bin.count(severity) / bin.total(), leastPart);
            heights.put(severity, part);
            rest -= severity == largest ? 0 : part;
        }
        heights.put(largest, rest);
        return heights;
    }

    private static double drawnHeight(Binning.Bin bin, double least) {
        return Math.max(bin.total(), least);
    }

    // One label over each bar, in the middle
    private static Map<String, Object> countsOf(List<Binning.Bin> bins, double least) {
        final List<Object> x = list();
        final List<Object> y = list();
        final List<Object> label = list();
        for (Binning.Bin bin : bins) {
            x.add(centre(bin));
            y.add(drawnHeight(bin, least));
            label.add(NumberTexts.formatCount(bin.total()));
        }
        return map("x", x, "y", y, "label", label);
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

        // of the edges on the logarithmic scale, which go to it and back
        private static final double EDGE_NOISE = 1e-6;

        private final Binning.Result bins;
        private final boolean percent;
        private final boolean whole;
        private final boolean closedAbove;
        private final double min;
        private final double max;
        private final ValueScale valueScale;

        RangeLabels(ChartData data, Binning.Result bins, ValueScale valueScale) {
            this.bins = bins;
            this.valueScale = valueScale;
            percent = data.isRatio();
            whole = Binning.isIntegral(data);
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
            final boolean first = bin == bins.bins().get(0);
            if (bins.integral() && Binning.isWhole(lower) && Binning.isWhole(upper)) {
                if (!closedAbove) {
                    upper--;
                } else if (!first) {
                    lower++;
                }
            }
            if (first) {
                lower = Math.max(lower, min);   // which the first bar has, also when it starts at it
            }
            if (bin == bins.bins().get(bins.bins().size() - 1)) {
                upper = Math.min(upper, max);
            }
            return lower >= upper
                    ? NumberTexts.format(lower, percent, width)
                    : NumberTexts.format(lower, percent, width) + "–" + NumberTexts.format(upper, percent, width);
        }

        // The edges are positions of the axis: the range is of the values, from the real minimum to the maximum, and with
        // whole numbers of those that are in the bar: "0", "3–4"
        private String logLabel(Binning.Bin bin) {
            double lower = valueScale.value(bin.lower());
            double upper = valueScale.value(bin.upper());
            if (whole) {
                lower = closedAbove ? Math.floor(lower + EDGE_NOISE) + 1 : Math.ceil(lower - EDGE_NOISE);
                upper = closedAbove ? Math.floor(upper + EDGE_NOISE) : Math.ceil(upper - EDGE_NOISE) - 1;
            }
            if (bin == bins.bins().get(0)) {
                lower = min;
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
