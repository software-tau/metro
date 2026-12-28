package stau.metro.ui.charts;

import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.Metric;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.run.LeftOut;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Source;
import stau.metro.ui.ImageFiles;
import stau.metro.ui.results.EvolutionData;

import javax.swing.Action;
import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static stau.metro.ui.charts.SpecLookup.scale;

/// MTR-82: the chart of the evolution of a column, which lets-plot must be able to build on each platform line.
@SuppressWarnings("unchecked")
public class EvolutionSpecTest extends BasePlatformTestCase {

    private static final Instant START = Instant.parse("2026-12-04T09:00:00Z");

    /// One point per total, the last one the run shown; the mean is half the total
    private static EvolutionData data(Metric metric, String element, Double... totals) {
        final List<EvolutionData.Point> points = new ArrayList<>();
        for (int i = 0; i < totals.length; i++) {
            final Double total = totals[i];
            points.add(new EvolutionData.Point(START.plusSeconds(3600L * i), "run " + (i + 1),
                    i == totals.length - 1, total, total == null ? null : total / 2, total));
        }
        return new EvolutionData(metric, element, points);
    }

    private static List<Map<String, Object>> layers(Map<String, Object> spec) {
        return (List<Map<String, Object>>) (List<?>) spec.get("layers");
    }

    private static List<Object> column(Map<String, Object> layer, String name) {
        return (List<Object>) ((Map<String, Object>) layer.get("data")).get(name);
    }

    public void testThreeRunsAreThreePointsOnALine() {
        final Map<String, Object> spec = EvolutionSpec.build(data(MethodMetrics.LINES_OF_CODE, null, 30.0, 40.0, 45.0),
                EvolutionData.Series.TOTAL);

        assertNull(PlotRenderer.validate(spec));
        final List<Map<String, Object>> layers = layers(spec);
        assertEquals("line", layers.get(0).get("geom"));
        assertEquals(List.of(1.0, 2.0, 3.0), column(layers.get(1), "x"));
        assertEquals(List.of(30.0, 40.0, 45.0), column(layers.get(1), "y"));
        // the run shown is ringed
        assertEquals(List.of(3.0), column(layers.get(2), "x"));
        assertEquals(List.of(1.0, 2.0, 3.0), scale(spec, "x").get("breaks"));
    }

    public void testARunWithoutAValueLeavesAGap() {
        final Map<String, Object> spec = EvolutionSpec.build(data(MethodMetrics.LINES_OF_CODE, null, 30.0, null, 45.0),
                EvolutionData.Series.TOTAL);

        assertNull(PlotRenderer.validate(spec));
        assertEquals(List.of(1.0, 3.0), column(layers(spec).get(1), "x"));
    }

    public void testASingleRunOrAConstantValueStillHasAnAxis() {
        for (EvolutionData data : List.of(data(MethodMetrics.LINES_OF_CODE, null, 30.0),
                data(MethodMetrics.LINES_OF_CODE, null, 0.0, 0.0))) {
            final Map<String, Object> spec = EvolutionSpec.build(data, EvolutionData.Series.TOTAL);
            assertNull(PlotRenderer.validate(spec));
            assertFalse(((List<Object>) scale(spec, "y").get("breaks")).isEmpty());
        }
    }

    public void testALongHistoryHasOnlySomeRunsLabelled() {
        final Double[] totals = new Double[40];
        for (int i = 0; i < totals.length; i++) {
            totals[i] = (double) i;
        }
        final Map<String, Object> spec = EvolutionSpec.build(data(MethodMetrics.LINES_OF_CODE, null, totals),
                EvolutionData.Series.TOTAL);

        assertNull(PlotRenderer.validate(spec));
        final List<Object> breaks = (List<Object>) scale(spec, "x").get("breaks");
        assertTrue(breaks.toString(), breaks.size() <= 8);
        assertEquals(List.of(0.5, 40.5), scale(spec, "x").get("limits"));
    }

    public void testARatioIsInPercent() {
        final Map<String, Object> spec = StauLocale.withOverride(Locale.ENGLISH, () -> EvolutionSpec.build(
                data(ClassMetrics.PERCENT_METHODS_JAVADOCED, null, 0.25, 0.5), EvolutionData.Series.MEAN));

        assertNull(PlotRenderer.validate(spec));
        final List<Object> labels = (List<Object>) scale(spec, "y").get("labels");
        assertTrue(labels.toString(), labels.stream().allMatch(label -> label.toString().endsWith("%")));
    }

    public void testTheSummarySaysTheChangeFromTheFirstRunToTheLast() {
        final EvolutionData data = data(MethodMetrics.LINES_OF_CODE, null, 30.0, 40.0, 45.0);

        assertEquals(List.of("Runs: 3", "These results (the point with a ring): 45", "From 30 (run 1) to 45 (run 3): +15"),
                StauLocale.withOverride(Locale.ENGLISH, () -> EvolutionSpec.summary(data, EvolutionData.Series.TOTAL)));
        assertEquals(List.of("Runs: 1", "These results (the point with a ring): 30",
                        "Only these results so far. Each run of this scope and profile that is saved in the history "
                                + "adds its point."),
                StauLocale.withOverride(Locale.ENGLISH, () -> EvolutionSpec.summary(
                        data(MethodMetrics.LINES_OF_CODE, null, 30.0), EvolutionData.Series.TOTAL)));
    }

    /// A saturated value stands for any greater one, so a difference from it is not known
    public void testASaturatedValueIsMoreThanItAndHasNoDifference() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final EvolutionData up = data(MethodMetrics.NPATH_COMPLEXITY, "p.A.a()", 100.0, 1e9);
            for (final EvolutionData.Series series : List.of(EvolutionData.Series.ELEMENT, EvolutionData.Series.TOTAL)) {
                assertEquals("From 100 (run 1) to >10⁹ (run 2)", EvolutionSpec.summary(up, series).getLast());
                assertEquals(List.of("run 1: 100", "run 2 (these results): >10⁹"),
                        column(layers(EvolutionSpec.build(up, series)).get(1), "tip"));
            }
            assertEquals("These results (the point with a ring): >10⁹",
                    EvolutionSpec.summary(up, EvolutionData.Series.TOTAL).get(1));
            assertEquals("From >10⁹ (run 1) to 100 (run 2)",
                    EvolutionSpec.summary(data(MethodMetrics.NPATH_COMPLEXITY, "p.A.a()", 1e9, 100.0),
                            EvolutionData.Series.ELEMENT).getLast());
            return null;
        });
    }

    /// The line would join values that are not of the same measurement, and without a word some would be missing
    public void testTheSummarySaysTheRunsLeftOut() {
        final EvolutionData values = data(MethodMetrics.LINES_OF_CODE, null, 30.0, 40.0);
        final EvolutionData data = new EvolutionData(values.metric(), null, values.points(), List.of(),
                Map.of(LeftOut.OTHER_VERSION, 3, LeftOut.OTHER_EXCLUDED_CODE, 1));

        assertEquals("Runs left out: another version of the plugin (3), another list of excluded code (1)",
                StauLocale.withOverride(Locale.ENGLISH,
                        () -> EvolutionSpec.summary(data, EvolutionData.Series.TOTAL)).getLast());
    }

    /// The chart does not say if a value is good or bad: the line of the run shown, the one with the ring, does. Only for
    /// the element, as the thresholds are not for a total nor for a mean
    public void testTheSummarySaysWhatTheThresholdsSayOfTheRunShown() {
        final List<Limit> limits = List.of(new Limit(Side.ABOVE, ThresholdLevel.WARNING, 31, Source.REFERENCE),
                new Limit(Side.ABOVE, ThresholdLevel.ERROR, 47, Source.REFERENCE));
        final EvolutionData values = data(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "p.A", 130.0, 126.0);
        final EvolutionData data = new EvolutionData(values.metric(), values.element(), values.points(), limits, Map.of());

        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("These results (the point with a ring): 126 > error 47 · reference threshold",
                    EvolutionSpec.summary(data, EvolutionData.Series.ELEMENT).get(1));
            assertEquals("These results (the point with a ring): 126", EvolutionSpec.summary(data, EvolutionData.Series.TOTAL).get(1));
            return null;
        });
    }

    private static EvolutionData complexity(Double... values) {
        final EvolutionData data = data(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "p.A", values);
        return new EvolutionData(data.metric(), data.element(), data.points(),
                List.of(new Limit(Side.ABOVE, ThresholdLevel.WARNING, 31, Source.REFERENCE),
                        new Limit(Side.ABOVE, ThresholdLevel.ERROR, 47, Source.REFERENCE)), Map.of());
    }

    private static List<Object> labels(Map<String, Object> spec) {
        return layers(spec).stream().map(layer -> layer.get("label")).filter(java.util.Objects::nonNull).toList();
    }

    public void testANearThresholdIsALineAndAFarOneAnArrow() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final Map<String, Object> near = EvolutionSpec.build(complexity(45.0, 52.0, 50.0),
                    EvolutionData.Series.ELEMENT);
            assertNull(PlotRenderer.validate(near));
            assertEquals(List.of("Error > 47 (reference)", "↓ Warning > 31 (reference)"), labels(near));
            assertEquals(List.of(47.0), layers(near).stream().filter(layer -> "segment".equals(layer.get("geom")))
                    .map(layer -> layer.get("yend")).toList());

            final Map<String, Object> far = EvolutionSpec.build(complexity(120.0, 130.0, 126.0),
                    EvolutionData.Series.ELEMENT);
            assertNull(PlotRenderer.validate(far));
            assertEquals(List.of("↓ Error > 47 (reference)", "↓ Warning > 31 (reference)"), labels(far));

            // they are not for the total
            assertEquals(List.of(), labels(EvolutionSpec.build(complexity(44.0, 52.0), EvolutionData.Series.TOTAL)));
            return null;
        });
    }

    /// 120 to 130 was drawn from the bottom to the top
    public void testASmallChangeIsDrawnSmall() {
        final Map<String, Object> spec = EvolutionSpec.build(data(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, null,
                120.0, 130.0), EvolutionData.Series.TOTAL);
        assertEquals(List.of(108.75, 141.25), scale(spec, "y").get("limits"));
    }

    public void testTheSeriesAreNamedAfterTheMetric() {
        final EvolutionData data = data(MethodMetrics.LINES_OF_CODE, "p.A.m()", 1.0);

        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("Total of Lines of Code (LOC)", EvolutionSpec.seriesTitle(data, EvolutionData.Series.TOTAL));
            assertEquals("Average of Lines of Code (LOC)", EvolutionSpec.seriesTitle(data, EvolutionData.Series.MEAN));
            assertEquals("Lines of Code (LOC) of p.A.m()",
                    EvolutionSpec.seriesTitle(data, EvolutionData.Series.ELEMENT));
            return null;
        });
    }

    /// The qualified name of an element did not fit on the y axis, which cut it at both ends: the axis gives the
    /// abbreviation of the metric and the name without its package, and the selector the whole title
    public void testTheAxisOfAnElementHasItsNameWithoutThePackage() {
        final EvolutionData data = data(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY,
                "org.apache.commons.collections4.IteratorUtils", 1.0, 2.0);

        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("WMC of IteratorUtils", EvolutionSpec.axisTitle(data, EvolutionData.Series.ELEMENT));
            assertEquals("WMC of IteratorUtils",
                    scale(EvolutionSpec.build(data, EvolutionData.Series.ELEMENT), "y").get("name"));
            assertEquals("Total of Weighted Method Complexity (WMC)",
                    EvolutionSpec.axisTitle(data, EvolutionData.Series.TOTAL));
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            assertEquals("WMC de IteratorUtils", EvolutionSpec.axisTitle(data, EvolutionData.Series.ELEMENT));
            return null;
        });
    }

    public void testANameWithoutPackageKeepsTheTypesAndTheMember() {
        assertEquals("IteratorUtils", EvolutionSpec.withoutPackage("org.apache.commons.collections4.IteratorUtils"));
        assertEquals("Box.get()", EvolutionSpec.withoutPackage("com.acme.core.Box.get()"));
        assertEquals("Box.Inner.put(int, String, List<Map.Entry<String, Box>>)", EvolutionSpec.withoutPackage(
                "com.acme.core.Box.Inner.put(int, java.lang.String, java.util.List<java.util.Map.Entry<java.lang.String, com.acme.core.Box>>)"));
        assertEquals("UtilsKt", EvolutionSpec.withoutPackage("p.UtilsKt"));
        assertEquals("org.apache.commons.collections4.map",
                EvolutionSpec.withoutPackage("org.apache.commons.collections4.map"));
    }

    /// MTR-107: the name of a metric may start with "Total" or "Average" ("Media" in Spanish), the words that the names
    /// of the series start with
    public void testTheSeriesOfAMetricNamedTotalOrAverageRepeatsNoWord() {
        for (final Locale locale : List.of(Locale.ENGLISH, StauLocale.SPANISH)) {
            StauLocale.withOverride(locale, () -> {
                for (final Metric metric : List.of(ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY,
                        ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY, ClassMetrics.AVERAGE_OPERATION_PARAMETERS)) {
                    final EvolutionData data = data(metric, null, 1.0);
                    for (final EvolutionData.Series series
                            : List.of(EvolutionData.Series.TOTAL, EvolutionData.Series.MEAN)) {
                        final String title = EvolutionSpec.seriesTitle(data, series);
                        final List<String> words = List.of(title.toLowerCase(locale).split("\\s+"));
                        assertFalse(title, words.subList(1, words.size()).contains(words.get(0)));
                    }
                }
                return null;
            });
        }
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("Total of CogCtotal", EvolutionSpec.seriesTitle(
                    data(ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY, null, 1.0), EvolutionData.Series.TOTAL));
            assertEquals("Average of " + ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY.getAbbreviation(),
                    EvolutionSpec.seriesTitle(data(ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY, null, 1.0),
                            EvolutionData.Series.MEAN));
            return null;
        });
    }

    /// CMP-12: runs of the same minute had the same label
    public void testTheDatesHaveTheSecondsWhenTwoInARowAreOfTheSameMinute() {
        final Instant first = LocalDateTime.of(2026, 12, 11, 13, 17, 5).atZone(ZoneId.systemDefault()).toInstant();

        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals(List.of("11 Dec 13:17", "11 Dec 13:18"),
                    EvolutionSpec.dateLabels(List.of(first, first.plusSeconds(60))));
            assertEquals(List.of("11 Dec 13:17:05", "11 Dec 13:17:25", "11 Dec 13:18:25"),
                    EvolutionSpec.dateLabels(List.of(first, first.plusSeconds(20), first.plusSeconds(80))));
            return null;
        });
    }

    /// FTEAM-07: the chart of the series shown can be written to a file, as those of the Charts window
    public void testTheDialogExportsTheSeriesShown() throws IOException {
        final EvolutionDialog<EvolutionData.Series> dialog = StauLocale.withOverride(Locale.ENGLISH,
                () -> new EvolutionDialog<>(getProject(),
                        new ColumnEvolution(data(MethodMetrics.LINES_OF_CODE, "p.A.m()", 30.0, 40.0))));
        final File file = FileUtil.createTempFile("evolution", ".svg", true);
        try {
            assertEquals("Export Chart...", dialog.exportAction().getValue(Action.NAME));
            assertEquals("Write the chart of the series shown to a PNG or SVG file",
                    dialog.exportAction().getValue(Action.SHORT_DESCRIPTION));
            assertTrue(dialog.exportAction().isEnabled());
            dialog.export().write(file.toPath());
            assertTrue(FileUtil.loadFile(file).contains("<svg"));
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
        assertEquals("v_G-evolution",
                ImageFiles.nameOf(MethodMetrics.CYCLOMATIC_COMPLEXITY.getAbbreviation(), "evolution"));
    }

    public void testTheDialogShowsTheElementFirstAndCanSwitchSeries() {
        final EvolutionDialog<EvolutionData.Series> dialog = StauLocale.withOverride(Locale.ENGLISH,
                () -> new EvolutionDialog<>(getProject(),
                        new ColumnEvolution(data(MethodMetrics.LINES_OF_CODE, "p.A.m()", 30.0, 40.0))));
        try {
            assertEquals("Evolution: Lines of Code (method)", dialog.getTitle());
            assertEquals(EvolutionData.Series.ELEMENT, dialog.selectedSeries());
            assertEquals(1, dialog.chartHolder().getComponentCount());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testADialogWithoutValuesSaysSo() {
        final EvolutionDialog<EvolutionData.Series> dialog = StauLocale.withOverride(Locale.ENGLISH,
                () -> new EvolutionDialog<>(getProject(),
                        new ColumnEvolution(data(MethodMetrics.NESTING_DEPTH, null, (Double) null))));
        try {
            assertNull(dialog.selectedSeries());
            assertFalse(dialog.exportAction().isEnabled());
            assertNull(dialog.export());
            assertEquals(List.of(), dialog.summaryLines());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }
}
