package stau.metro.ui.charts;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.PropertyKey;
import stau.metro.hotspots.HotSpotTrend;
import stau.metro.hotspots.HotSpotTrendTexts;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.run.RunHistory;
import stau.metro.thresholds.Severity;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

import static stau.metro.ui.charts.SpecSupport.list;
import static stau.metro.ui.charts.SpecSupport.map;
import static stau.metro.ui.charts.SpecSupport.plot;
import static stau.metro.ui.charts.SpecSupport.tipTooltips;

/// The evolution of the hot spots: all of them, those with errors and those with only warnings, in one chart from 0;
/// and the errors or the warnings alone, on the axis of their counts ([EvolutionAxis]), where a change of a few among
/// hundreds is seen. The lines are told apart by the shape of their points as well as by their color.
record HotSpotEvolution(@NotNull HotSpotTrend trend) implements Evolution<HotSpotEvolution.Series> {

    /// What a chart has
    enum Series {
        ALL("evolution.hot.spots.all", List.of(Line.ALL, Line.WARNINGS, Line.ERRORS)),
        ERRORS("evolution.hot.spots.errors", List.of(Line.ERRORS)),
        WARNINGS("evolution.hot.spots.warnings", List.of(Line.WARNINGS));

        private final String key;
        private final List<Line> lines;

        Series(@PropertyKey(resourceBundle = MetroBundle.BUNDLE) String key, List<Line> lines) {
            this.key = key;
            this.lines = lines;
        }
    }

    private enum Line {
        // a circle, a diamond and a square, filled
        ALL("evolution.hot.spots.legend.all", 16, HotSpotTrend.Point::total),
        WARNINGS("evolution.hot.spots.warnings", 18, HotSpotTrend.Point::warnings),
        ERRORS("evolution.hot.spots.errors", 15, HotSpotTrend.Point::errors);

        private final String key;
        private final int shape;
        private final ToIntFunction<HotSpotTrend.Point> count;

        Line(@PropertyKey(resourceBundle = MetroBundle.BUNDLE) String key, int shape,
             ToIntFunction<HotSpotTrend.Point> count) {
            this.key = key;
            this.shape = shape;
            this.count = count;
        }

        String color() {
            return switch (this) {
                case ALL -> ChartTheme.foreground();
                case WARNINGS -> ChartTheme.zoneHex(Severity.WARNING);
                case ERRORS -> ChartTheme.zoneHex(Severity.ERROR);
            };
        }
    }

    @Override
    public @NotNull @Nls String title() {
        return MetroBundle.message("evolution.hot.spots.title");
    }

    @Override
    public @NotNull List<Series> series() {
        return List.of(Series.values());
    }

    @Override
    public @NotNull @Nls String seriesTitle(@NotNull Series series) {
        return MetroBundle.message(series.key);
    }

    @Override
    public boolean hasValues(@NotNull Series series) {
        return !trend.points().isEmpty();
    }

    @Override
    public @NotNull Map<String, Object> build(@NotNull Series series) {
        final List<HotSpotTrend.Point> points = trend.points();
        final List<Object> layers = list();
        final List<Object> names = list();
        final List<Object> colors = list();
        final List<Object> shapes = list();
        int lowest = Integer.MAX_VALUE;
        int highest = 0;
        for (Line line : series.lines) {
            final String name = MetroBundle.message(line.key);
            names.add(name);
            colors.add(line.color());
            shapes.add(line.shape);
            layers.addAll(layersOf(line, name));
            lowest = Math.min(lowest, points.stream().mapToInt(line.count).min().orElse(0));
            highest = Math.max(highest, points.stream().mapToInt(line.count).max().orElse(0));
        }
        final boolean several = series.lines.size() > 1;
        final List<Instant> moments =
                points.stream().map(point -> RunHistory.momentOf(point.timestamp())).toList();
        // several lines are compared with one another, from 0
        final Map<String, Object> counts = EvolutionAxis.of(several ? 0 : lowest, highest, false, List.of())
                .scale(MetroBundle.message(series.key), true, false);
        final List<Object> scales = list(EvolutionSpec.xScale(moments), counts);
        for (Map<String, Object> scale : List.of(map("aesthetic", "color", "values", colors),
                map("aesthetic", "shape", "values", shapes))) {
            // one legend for both: the same name and breaks; one line alone is named by the axis
            scale.putAll(map("name", "", "limits", new ArrayList<>(names)));
            if (!several) {
                scale.put("guide", "none");
            }
            scales.add(scale);
        }
        return plot(layers, scales);
    }

    private List<Object> layersOf(Line line, String name) {
        final List<Object> x = list();
        final List<Object> y = list();
        final List<Object> names = list();
        final List<Object> tips = list();
        final List<Object> ring = list();
        final List<Object> ringY = list();
        final List<HotSpotTrend.Point> points = trend.points();
        for (int i = 0; i < points.size(); i++) {
            final HotSpotTrend.Point point = points.get(i);
            final double count = line.count.applyAsInt(point);
            x.add(i + 1.0);
            y.add(count);
            names.add(name);
            tips.add(MetroBundle.message(
                    point.current() ? "evolution.hot.spots.tip.current" : "evolution.hot.spots.tip",
                    point.timestamp().toDisplayString(), NumberTexts.formatCount(point.total()),
                    NumberTexts.formatCount(point.errors()), NumberTexts.formatCount(point.warnings())));
            if (point.current()) {
                ring.add(i + 1.0);
                ringY.add(count);
            }
        }
        final List<Object> layers = list(
                map("geom", "line", "data", map("x", x, "y", y, "line", names),
                        "mapping", map("x", "x", "y", "y", "color", "line"), "size", 1.2, "tooltips", "none",
                        "show_legend", false),
                map("geom", "point", "data", map("x", new ArrayList<>(x), "y", new ArrayList<>(y),
                                "line", new ArrayList<>(names), "tip", tips),
                        "mapping", map("x", "x", "y", "y", "color", "line", "shape", "line"), "size", 4.0,
                        "tooltips", tipTooltips()));
        if (!ring.isEmpty()) {
            // a ring around the point of the run shown, as in the evolution of a column
            layers.add(map("geom", "point", "data", map("x", ring, "y", ringY), "mapping", map("x", "x", "y", "y"),
                    "shape", 1, "size", 7.5, "color", ChartTheme.foreground(), "tooltips", "none"));
        }
        return layers;
    }

    @Override
    public @NotNull List<@NotNull String> summary(@NotNull Series series) {
        final List<String> lines = new ArrayList<>(HotSpotTrendTexts.explanation(trend));
        final HotSpotTrend.Point current = trend.current();
        if (current != null) {
            lines.add(0, MetroBundle.message("evolution.hot.spots.current", NumberTexts.formatCount(current.total()),
                    NumberTexts.formatCount(current.errors()), NumberTexts.formatCount(current.warnings())));
        }
        return lines;
    }

    @Override
    @SuppressWarnings("HardCodedStringLiteral")
    public @NotNull String subject() {
        return "hot-spots";
    }
}
