package stau.metro.ui.charts;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;
import stau.metro.core.Metric;
import stau.metro.help.ThresholdTexts;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.i18n.StauLocale;
import stau.metro.run.MeasurementTexts;
import stau.metro.thresholds.ThresholdResolver;
import stau.metro.ui.results.EvolutionData;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static stau.metro.ui.charts.SpecSupport.*;

/**
 * The evolution of a column over the runs of the history: one series ({@link EvolutionData.Series}) as a line with a
 * point per run, the runs in their order on the x axis with their date, the run the results show marked, and the
 * thresholds of an element ({@link EvolutionAxis}).
 */
final class EvolutionSpec {

    private static final int MAX_X_LABELS = 8;
    // Half a run before the first one, whose position is 1
    private static final double X_START = 0.5;
    private static final String DATE_PATTERN = "d MMM HH:mm";
    private static final String DATE_PATTERN_WITH_SECONDS = "d MMM HH:mm:ss";

    private EvolutionSpec() {
    }

    /**
     * @return whether the series has a value to draw
     */
    static boolean hasValues(@NotNull EvolutionData data, @NotNull EvolutionData.Series series) {
        return data.points().stream().anyMatch(point -> finite(point.of(series)));
    }

    /**
     * @param series one of {@link EvolutionData#series()}
     */
    static @NotNull Map<String, Object> build(@NotNull EvolutionData data, @NotNull EvolutionData.Series series) {
        final boolean percent = data.isRatio();
        final List<Object> x = list();
        final List<Object> y = list();
        final List<Object> tip = list();
        final List<Object> currentX = list();
        final List<Object> currentY = list();
        boolean integral = !percent;
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        final List<EvolutionData.Point> points = data.points();
        for (int i = 0; i < points.size(); i++) {
            final EvolutionData.Point point = points.get(i);
            final Double value = point.of(series);
            if (!finite(value)) {
                continue;
            }
            final double position = i + 1;
            x.add(position);
            y.add(value);
            tip.add(MetroBundle.message(point.current() ? "evolution.tip.current" : "evolution.tip",
                    point.label(), ChartTexts.value(data.metric(), value)));
            integral &= Binning.isWhole(value);
            min = Math.min(min, value);
            max = Math.max(max, value);
            if (point.current()) {
                currentX.add(position);
                currentY.add(value);
            }
        }
        // not the color of a zone, which would say that the values are good
        final String color = ChartTheme.foreground();
        // the thresholds are for the values of the elements, not for their total or their mean
        final EvolutionAxis axis = EvolutionAxis.of(min, max, percent,
                series == EvolutionData.Series.ELEMENT ? data.limits() : List.of());
        final double end = points.size() + 0.5;
        final List<Object> layers = list();
        layers.addAll(axis.limitLayers(x, y, X_START, end, limit -> ChartTexts.limit(limit, percent)));
        layers.addAll(list(
                map("geom", "line", "data", map("x", x, "y", y), "mapping", map("x", "x", "y", "y"),
                        "color", color, "size", 1.2, "tooltips", "none"),
                map("geom", "point", "data", map("x", copy(x), "y", copy(y), "tip", tip),
                        "mapping", map("x", "x", "y", "y"), "color", color, "size", 3.5,
                        "tooltips", tipTooltips())));
        if (!currentX.isEmpty()) {
            // a ring around the point of the run shown
            layers.add(map("geom", "point", "data", map("x", currentX, "y", currentY),
                    "mapping", map("x", "x", "y", "y"), "shape", 1, "size", 7.0,
                    "color", ChartTheme.foreground(), "tooltips", "none"));
        }
        return plot(layers, list(xScale(points.stream().map(EvolutionData.Point::moment).toList()),
                axis.scale(axisTitle(data, series), integral, percent)));
    }

    // The runs in their order, with their date; a long history has only some of them labelled
    static @NotNull Map<String, Object> xScale(@NotNull List<Instant> runs) {
        final int every = Math.max(1, (int) Math.ceil(runs.size() / (double) MAX_X_LABELS));
        final List<Object> breaks = list();
        final List<Instant> moments = new ArrayList<>();
        for (int i = 0; i < runs.size(); i += every) {
            breaks.add((double) (i + 1));
            moments.add(runs.get(i));
        }
        return map("aesthetic", "x", "name", MetroBundle.message("evolution.axis.runs"), "breaks", breaks,
                "labels", new ArrayList<Object>(dateLabels(moments)), "limits", list(X_START, runs.size() + 0.5));
    }

    // To the minute; with the seconds in all of them when two in a row would read the same
    static List<String> dateLabels(List<Instant> moments) {
        final List<String> labels = dateLabels(moments, DATE_PATTERN);
        for (int i = 1; i < labels.size(); i++) {
            if (labels.get(i).equals(labels.get(i - 1))) {
                return dateLabels(moments, DATE_PATTERN_WITH_SECONDS);
            }
        }
        return labels;
    }

    private static List<String> dateLabels(List<Instant> moments, String pattern) {
        final DateTimeFormatter format = DateTimeFormatter.ofPattern(pattern, StauLocale.current())
                .withZone(ZoneId.systemDefault());
        return moments.stream().map(format::format).toList();
    }

    /**
     * @return what the series is, for the axis and the selector of the dialog
     */
    static @NotNull @Nls String seriesTitle(@NotNull EvolutionData data, @NotNull EvolutionData.Series series) {
        final String metric = ChartTexts.axisTitle(data.metric());
        return switch (series) {
            case ELEMENT -> MetroBundle.message("evolution.series.element", metric, String.valueOf(data.element()));
            case TOTAL -> MetroBundle.message("evolution.series.total",
                    hasInItsName(data.metric(), "ui.table.row-total") ? data.metric().getAbbreviation() : metric);
            case MEAN -> MetroBundle.message("evolution.series.mean",
                    hasInItsName(data.metric(), "ui.table.row-mean") ? data.metric().getAbbreviation() : metric);
        };
    }

    // "Average of Average Method Complexity" and "Total of Total Cognitive Complexity" repeat the word: the
    // abbreviation does for a metric that has it in its name. The word is that of the row of the table with
    // the same figure
    private static boolean hasInItsName(Metric metric,
                                        @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String rowKey) {
        final Locale locale = StauLocale.current();
        final String word = MetroBundle.message(rowKey).toLowerCase(locale);
        return List.of(metric.getDisplayName().toLowerCase(locale).split("\\s+")).contains(word);
    }

    /**
     * @return the title of the y axis: that of the series, but for an element, whose qualified name is too long for the
     * axis, its abbreviation and its name without the package (the selector of the dialog gives the whole name)
     */
    static @NotNull @Nls String axisTitle(@NotNull EvolutionData data, @NotNull EvolutionData.Series series) {
        if (series != EvolutionData.Series.ELEMENT) {
            return seriesTitle(data, series);
        }
        return MetroBundle.message("evolution.axis.element", data.metric().getAbbreviation(),
                withoutPackage(String.valueOf(data.element())));
    }

    /**
     * @return the name of a class or a member without its package, and the types of its parameters without theirs:
     * {@code com.acme.core.Box.get(java.lang.String)} is {@code Box.get(String)}; a name without a type, such as that
     * of a package, as it is
     */
    static @NotNull String withoutPackage(@NotNull String name) {
        final int open = name.indexOf('(');
        final String head = open < 0 ? name : name.substring(0, open);
        final String[] parts = head.split("\\.");
        int first = -1;
        for (int i = 0; i < parts.length; i++) {
            if (!parts[i].isEmpty() && Character.isUpperCase(parts[i].charAt(0))) {
                first = i;
                break;
            }
        }
        if (first < 0) {
            return name;
        }
        final String shortHead = String.join(".", java.util.Arrays.copyOfRange(parts, first, parts.length));
        return open < 0 ? shortHead
                : shortHead + name.substring(open).replaceAll("(?<![\\w$])(?:[a-z_][\\w$]*\\.)+(?=[A-Za-z_$])", "");
    }

    /**
     * @return the sentences under the chart: how many runs it has, the value of the run shown, which the chart rings,
     * with what the thresholds say of it when it is of an element, the change from the first value to the last, whose
     * difference is not known when the metric saturates at one of them, and the runs that are not in the chart
     */
    static @NotNull List<String> summary(@NotNull EvolutionData data, @NotNull EvolutionData.Series series) {
        final List<String> lines = new ArrayList<>(4);
        lines.add(MetroBundle.message("evolution.runs", NumberTexts.formatCount(data.points().size())));
        data.points().stream().filter(point -> point.current() && finite(point.of(series))).findFirst()
                .ifPresent(shown -> lines.add(MetroBundle.message("evolution.current",
                        currentValue(data, series, shown.of(series)))));
        final EvolutionData.Point first = firstWithValue(data, series, false);
        final EvolutionData.Point last = firstWithValue(data, series, true);
        if (first != null && last != null && first != last) {
            final Metric metric = data.metric();
            final double from = first.of(series);
            final double to = last.of(series);
            final String before = ChartTexts.value(metric, from);
            final String after = ChartTexts.value(metric, to);
            lines.add(ChartTexts.isSaturated(metric, from) || ChartTexts.isSaturated(metric, to)
                    ? MetroBundle.message("evolution.change.unknown", before, first.label(), after, last.label())
                    : MetroBundle.message("evolution.change", before, first.label(), after, last.label(),
                            NumberTexts.formatDelta(to - from, data.isRatio())));
        } else if (data.points().size() < 2) {
            lines.add(MetroBundle.message("evolution.single"));
        }
        final String leftOut = MeasurementTexts.ofLeftOut(data.leftOut());
        if (leftOut != null) {
            lines.add(leftOut);
        }
        return lines;
    }

    // The thresholds are for the values of the elements, not for their total or their mean
    private static @Nls String currentValue(EvolutionData data, EvolutionData.Series series, double value) {
        return series == EvolutionData.Series.ELEMENT
                ? ThresholdTexts.valueLine(data.metric(), value, ThresholdResolver.assess(data.limits(), value))
                : ChartTexts.value(data.metric(), value);
    }

    private static @Nullable EvolutionData.Point firstWithValue(EvolutionData data, EvolutionData.Series series,
                                                                boolean fromTheEnd) {
        final List<EvolutionData.Point> points = data.points();
        for (int k = 0; k < points.size(); k++) {
            final EvolutionData.Point point = points.get(fromTheEnd ? points.size() - 1 - k : k);
            if (finite(point.of(series))) {
                return point;
            }
        }
        return null;
    }

    private static boolean finite(@Nullable Double value) {
        return value != null && Double.isFinite(value);
    }
}
