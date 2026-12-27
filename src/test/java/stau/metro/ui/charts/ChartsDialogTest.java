package stau.metro.ui.charts;

import com.intellij.ide.ui.LafManager;
import com.intellij.ide.ui.LafManagerListener;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.ui.UIUtil;
import stau.metro.i18n.MetroBundle;
import stau.metro.catalog.Direction;
import stau.metro.core.Metric;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartElement;
import stau.metro.ui.results.ChartSource;

import javax.accessibility.AccessibleRole;
import javax.swing.*;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class ChartsDialogTest extends BasePlatformTestCase {

    private static ChartElement element(String name, Double current, Double previous) {
        return new ChartElement(name, current, previous, current == null ? Severity.NONE : Severity.OK,
                previous == null ? Severity.NONE : Severity.OK);
    }

    private ChartsDialog open(ChartData data) {
        return StauLocale.withOverride(Locale.ENGLISH, () -> new ChartsDialog(getProject(), data, name -> true));
    }

    public void testCountMetricWithoutSnapshot() {
        final ChartsDialog dialog = open(new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                List.of(), false, List.of(element("a", 1.0, null), element("b", null, null))));
        try {
            assertEquals(List.of("Distribution", "Cumulative", "Concentration"), dialog.tabTitles());
            assertEquals(0, dialog.selectedTab());
            assertEquals("Elements in the table: 2 · without value: 1",
                    StauLocale.withOverride(Locale.ENGLISH, dialog::contextLine));
            assertTrue(dialog.getTitle(), dialog.getTitle().startsWith("Charts: Cyclomatic Complexity (method) · "));
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    // CMP-12: the names of the tabs are terms of statistics; the tooltip of each one is the question it answers
    public void testEachTabHasTheQuestionItAnswersAsItsTooltip() {
        final ChartsDialog dialog = open(new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                List.of(), true, List.of(element("a", 1.0, 2.0))));
        try {
            final List<String> tooltips = new ArrayList<>();
            for (int i = 0; i < dialog.tabTitles().size(); i++) {
                tooltips.add(dialog.tabTooltip(i));
            }
            assertEquals(List.of("How are the values spread, and how many are beyond a threshold?",
                    "What share of the elements is at or below a value?",
                    "Which elements add up to most of the total?", "What changed since the earlier results?"),
                    tooltips);
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    // G-08: the title says when the data it shows were taken
    public void testTheTitleHasTheTimeOfTheData() {
        final ChartData data = new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                List.of(), false, List.of(element("a", 1.0, null)));
        final ChartsDialog dialog = StauLocale.withOverride(Locale.ENGLISH,
                () -> new ChartsDialog(getProject(), data, name -> true, LocalTime.of(14, 32)));
        try {
            assertEquals("Charts: Cyclomatic Complexity (method) · 14:32", dialog.getTitle());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    // "Classes: 492" and, below, "Elements in the table: 492"
    public void testTheCountOfTheTableIsNotRepeatedWhereTheTabSaysIt() {
        final ChartsDialog dialog = open(new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                List.of(), false, List.of(element("a", 1.0, null), element("b", 2.0, null))));
        try {
            assertEquals("", dialog.contextLine().strip());
            StauLocale.withOverride(Locale.ENGLISH, () -> {
                dialog.selectTab(1);
                return null;
            });
            assertEquals("Cumulative", dialog.tabTitles().get(1));
            assertEquals("Elements in the table: 2", dialog.contextLine());
            dialog.selectTab(0);
            assertEquals("", dialog.contextLine().strip());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    // A drawing says nothing to a screen reader
    public void testTheChartHasItsTextForAScreenReader() {
        final ChartsDialog dialog = open(new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                List.of(new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE)), false,
                List.of(element("a", 1.0, null), element("b", 2.0, null), element("c", 30.0, null))));
        try {
            final DescribedChart chart = UIUtil.findComponentOfType(dialog.tabContent(0), DescribedChart.class);
            assertNotNull(chart);
            assertEquals("Distribution: Cyclomatic Complexity (v(G))",
                    chart.getAccessibleContext().getAccessibleName());
            final String text = chart.getAccessibleContext().getAccessibleDescription();
            assertTrue(text, text.startsWith("Error > 20 (reference). "));
            assertTrue(text, text.contains(": 1"));
            assertEquals(AccessibleRole.ICON, chart.getAccessibleContext().getAccessibleRole());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testContextLineCountsOutOfScaleValues() {
        final ChartsDialog dialog = open(new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                List.of(), false, List.of(element("a", 1.0, null), element("b", 2.0, null), element("c", null, null)),
                1));
        try {
            assertEquals("Elements in the table: 3 · out of scale (±∞): 1",
                    StauLocale.withOverride(Locale.ENGLISH, dialog::contextLine));
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testSnapshotOpensOnChanges() {
        final ChartsDialog dialog = open(new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                List.of(), true, List.of(element("a", 3.0, 1.0))));
        try {
            assertEquals(List.of("Distribution", "Cumulative", "Concentration", "Changes"), dialog.tabTitles());
            assertEquals(3, dialog.selectedTab());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testThemeChangeRebuildsTheTabs() {
        final ChartsDialog dialog = open(new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                List.of(), false, List.of(element("a", 1.0, null), element("b", 4.0, null))));
        try {
            final JComponent before = dialog.tabContent(0);

            ApplicationManager.getApplication().getMessageBus().syncPublisher(LafManagerListener.TOPIC)
                    .lookAndFeelChanged(LafManager.getInstance());

            assertNotSame(before, dialog.tabContent(0));
            assertEquals(3, dialog.tabTitles().size());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testOnlyTheInitialTabIsBuiltUntilAnotherIsSelected() {
        final ChartsDialog dialog = open(new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                List.of(), false, List.of(element("a", 1.0, null), element("b", 4.0, null))));
        try {
            assertTrue(dialog.isBuilt(0));
            assertFalse(dialog.isBuilt(1));
            assertFalse(dialog.isBuilt(2));

            dialog.select(1);
            assertTrue(dialog.isBuilt(1));
            assertFalse(dialog.isBuilt(2));

            final JComponent cumulative = dialog.tabContent(1);
            dialog.select(0);
            dialog.select(1);
            assertSame(cumulative, dialog.tabContent(1));
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    // The chart of a tab can be written to a file; a table cannot
    public void testOnlyTheTabsWithAChartCanBeExported() {
        final ChartData data = new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                List.of(), false, List.of(element("a", 1.0, null), element("b", 4.0, null)));
        final ChartsDialog dialog = open(data);
        try {
            final List<String> titles = dialog.tabTitles();
            for (int i = 0; i < titles.size(); i++) {
                dialog.selectTab(i);
                final boolean chart = List.of("Distribution", "Cumulative").contains(titles.get(i));
                assertEquals(titles.get(i), chart, dialog.canExport());
                // a disabled button says why
                assertEquals(titles.get(i), MetroBundle.message(chart ? "charts.export.hint" : "charts.export.unavailable"),
                        dialog.exportHint());
            }
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testThemeChangeLeavesUnselectedTabsUnbuilt() {
        final ChartsDialog dialog = open(new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                List.of(), false, List.of(element("a", 1.0, null))));
        try {
            dialog.select(1);
            ApplicationManager.getApplication().getMessageBus().syncPublisher(LafManagerListener.TOPIC)
                    .lookAndFeelChanged(LafManager.getInstance());
            assertTrue(dialog.isBuilt(1));
            assertFalse(dialog.isBuilt(0));
            dialog.select(0);
            assertTrue(dialog.isBuilt(0));
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testChangesWithoutThresholdsHasNoChartToExport() {
        final ChartsDialog dialog = open(new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                List.of(), true, List.of(element("a", 3.0, 1.0))));
        try {
            dialog.selectTab(dialog.tabTitles().indexOf("Changes"));
            assertFalse(dialog.canExport());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    private static ChartData counts(Double... values) {
        final List<ChartElement> elements = new java.util.ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            elements.add(element("e" + i, values[i], null));
        }
        return new ChartData(MethodMetrics.LINES_OF_CODE, Direction.HIGHER_IS_WORSE, List.of(), false, elements);
    }

    // The logarithmic scale redraws the tabs that have a value axis, and only those
    public void testTheLogScaleRedrawsTheTabsWithAValueAxis() {
        final ChartsDialog dialog = open(counts(0.0, 3.0, 40.0, 900.0));
        try {
            final List<String> titles = dialog.tabTitles();
            final int distributionTab = titles.indexOf("Distribution");
            final int cumulativeTab = titles.indexOf("Cumulative");
            final int concentrationTab = titles.indexOf("Concentration");
            // the tabs are built when selected
            for (int i = 0; i < titles.size(); i++) {
                dialog.select(i);
            }
            dialog.select(distributionTab);
            final JComponent distribution = dialog.tabContent(distributionTab);
            final JComponent cumulative = dialog.tabContent(cumulativeTab);
            final JComponent concentration = dialog.tabContent(concentrationTab);
            assertFalse(dialog.isLogScale());

            dialog.setLogScale(true);

            assertTrue(dialog.isLogScale());
            assertNotSame(distribution, dialog.tabContent(distributionTab));
            // the tabs with a value axis that are not shown are built again when selected
            assertFalse(dialog.isBuilt(cumulativeTab));
            assertTrue(dialog.isBuilt(concentrationTab));
            dialog.select(cumulativeTab);
            assertNotSame(cumulative, dialog.tabContent(cumulativeTab));
            assertSame(concentration, dialog.tabContent(concentrationTab));

            dialog.setLogScale(false);

            assertFalse(dialog.isLogScale());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testTheLogScaleIsOnlyOfferedWhereItApplies() {
        final ChartsDialog dialog = open(counts(0.0, 3.0, 40.0));
        try {
            final List<String> titles = dialog.tabTitles();
            for (int i = 0; i < titles.size(); i++) {
                dialog.selectTab(i);
                assertEquals(titles.get(i), List.of("Distribution", "Cumulative").contains(titles.get(i)),
                        dialog.canChooseScale());
            }
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testNegativeValuesHaveNoLogScale() {
        final ChartsDialog dialog = open(counts(-3.0, 3.0, 40.0));
        try {
            assertFalse(dialog.canChooseScale());

            dialog.setLogScale(true);

            assertFalse(dialog.isLogScale());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testTheLogScaleSurvivesAThemeChange() {
        final ChartsDialog dialog = open(counts(0.0, 3.0, 40.0));
        try {
            dialog.setLogScale(true);

            ApplicationManager.getApplication().getMessageBus().syncPublisher(LafManagerListener.TOPIC)
                    .lookAndFeelChanged(LafManager.getInstance());

            assertTrue(dialog.isLogScale());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    /// A table of methods with two metrics, the second with a snapshot: its data are made when it is asked for
    private static final class TwoMetrics implements ChartSource {
        final List<Metric> asked = new ArrayList<>();
        final ChartData complexity = new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                List.of(), false, List.of(element("a", 1.0, null), element("b", 4.0, null)));
        final ChartData lines = new ChartData(MethodMetrics.LINES_OF_CODE, Direction.HIGHER_IS_WORSE, List.of(), true,
                List.of(element("a", 10.0, 8.0), element("b", 40.0, null), element("c", null, null)));

        @Override
        public List<Metric> metrics() {
            return List.of(MethodMetrics.CYCLOMATIC_COMPLEXITY, MethodMetrics.LINES_OF_CODE);
        }

        @Override
        public Metric initial() {
            return MethodMetrics.CYCLOMATIC_COMPLEXITY;
        }

        @Override
        public ChartData data(Metric metric) {
            asked.add(metric);
            return metric == MethodMetrics.CYCLOMATIC_COMPLEXITY ? complexity : lines;
        }
    }

    private ChartsDialog open(ChartSource source) {
        return StauLocale.withOverride(Locale.ENGLISH,
                () -> new ChartsDialog(getProject(), source, name -> true, LocalTime.of(14, 32)));
    }

    public void testTheSelectorOffersTheMetricsOfTheTableAndStartsOnTheInitialOne() {
        final TwoMetrics source = new TwoMetrics();
        final ChartsDialog dialog = open(source);
        try {
            assertEquals(List.of(MethodMetrics.CYCLOMATIC_COMPLEXITY, MethodMetrics.LINES_OF_CODE),
                    dialog.selectableMetrics());
            assertEquals(MethodMetrics.CYCLOMATIC_COMPLEXITY, dialog.currentMetric());
            assertTrue(dialog.isSelectorShown());
            assertEquals(List.of(MethodMetrics.CYCLOMATIC_COMPLEXITY), source.asked);   // the others, when chosen
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testSwitchingMetricRebuildsTabsTitleAndContext() {
        final ChartsDialog dialog = open(new TwoMetrics());
        try {
            assertEquals(List.of("Distribution", "Cumulative", "Concentration"), dialog.tabTitles());
            assertEquals("Charts: Cyclomatic Complexity (method) · 14:32", dialog.getTitle());

            dialog.selectMetric(MethodMetrics.LINES_OF_CODE);

            assertEquals(MethodMetrics.LINES_OF_CODE, dialog.currentMetric());
            // the second metric has a snapshot, which adds Changes, and opens on it
            assertEquals(List.of("Distribution", "Cumulative", "Concentration", "Changes"), dialog.tabTitles());
            assertEquals("Charts: Lines of Code (method) · 14:32", dialog.getTitle());
            assertEquals("Elements in the table: 3 · without value: 1",
                    StauLocale.withOverride(Locale.ENGLISH, dialog::contextLine));
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testSwitchingMetricKeepsTheTabWhenTheNewMetricHasIt() {
        final ChartsDialog dialog = open(new TwoMetrics());
        try {
            dialog.selectTab(dialog.tabTitles().indexOf("Cumulative"));

            dialog.selectMetric(MethodMetrics.LINES_OF_CODE);

            assertEquals("Cumulative", dialog.tabTitles().get(dialog.selectedTab()));

            dialog.selectTab(dialog.tabTitles().indexOf("Changes"));
            dialog.selectMetric(MethodMetrics.CYCLOMATIC_COMPLEXITY);

            // without a snapshot there is no Changes tab: it opens on the first, as a metric does
            assertEquals("Distribution", dialog.tabTitles().get(dialog.selectedTab()));
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testTheExportAndTheScaleFollowTheMetric() {
        final TwoMetrics source = new TwoMetrics();
        final ChartsDialog dialog = open(source);
        try {
            dialog.setLogScale(true);
            assertTrue(dialog.isLogScale());

            dialog.selectMetric(MethodMetrics.LINES_OF_CODE);

            assertTrue(dialog.isLogScale());             // the choice stays
            assertTrue(dialog.canChooseScale());
            assertTrue(dialog.canExport());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testWithOneMetricThereIsNothingToSwitchTo() {
        final ChartsDialog dialog = open(new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                Direction.HIGHER_IS_WORSE, List.of(), false, List.of(element("a", 1.0, null))));
        try {
            assertEquals(List.of(MethodMetrics.CYCLOMATIC_COMPLEXITY), dialog.selectableMetrics());
            assertFalse(dialog.isSelectorShown());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testThemeChangeKeepsTheMetricSwitchedTo() {
        final ChartsDialog dialog = open(new TwoMetrics());
        try {
            dialog.selectMetric(MethodMetrics.LINES_OF_CODE);
            final JComponent before = dialog.tabContent(0);

            ApplicationManager.getApplication().getMessageBus().syncPublisher(LafManagerListener.TOPIC)
                    .lookAndFeelChanged(LafManager.getInstance());

            assertNotSame(before, dialog.tabContent(0));
            assertEquals(4, dialog.tabTitles().size());
            assertEquals(MethodMetrics.LINES_OF_CODE, dialog.currentMetric());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testRecursiveMetricOnlyHasChanges() {
        final ChartsDialog dialog = open(new ChartData(PackageMetrics.LINES_OF_CODE_RECURSIVE,
                Direction.NEUTRAL, List.of(), true, List.of(element("p", 10.0, 8.0))));
        try {
            assertEquals(List.of("Changes"), dialog.tabTitles());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }
}
