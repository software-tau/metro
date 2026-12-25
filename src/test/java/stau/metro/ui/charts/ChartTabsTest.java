package stau.metro.ui.charts;

import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.ui.UIUtil;
import stau.metro.catalog.Direction;
import stau.metro.core.Metric;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartElement;

import javax.swing.*;
import java.util.List;
import java.util.Map;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;
import static stau.metro.thresholds.Severity.*;

public class ChartTabsTest extends BasePlatformTestCase {

    private static final List<Limit> CC_LIMITS = List.of(
            new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10, Source.REFERENCE),
            new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE));

    private static ChartElement now(String name, double value, Severity zone) {
        return new ChartElement(name, value, null, zone, NONE);
    }

    private static ChartElement both(String name, Double before, Double after, Severity zoneBefore,
                                     Severity zoneAfter) {
        return new ChartElement(name, after, before, zoneAfter, zoneBefore);
    }

    private static ChartData complexity(List<ChartElement> elements, boolean snapshot) {
        return new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE, CC_LIMITS, snapshot,
                elements);
    }

    public void testDistributionSummaryCountsZones() {
        final ChartData data = complexity(List.of(now("a", 4, OK), now("b", 12, WARNING), now("c", 23, ERROR),
                now("d", 5, OK)), false);

        assertEquals(List.of("Methods: 4 · OK: 2 · warnings: 1 · errors: 1"),
                english(() -> new DistributionTab(data).summary()));
        assertEquals(List.of("Métodos: 4 · correcto: 2 · avisos: 1 · errores: 1"),
                StauLocale.withOverride(StauLocale.SPANISH, () -> new DistributionTab(data).summary()));
    }

    public void testDistributionWithoutThresholds() {
        final Metric loc = MethodMetrics.LINES_OF_CODE;
        final ChartData data = new ChartData(loc, Direction.HIGHER_IS_WORSE, List.of(), false,
                List.of(now("a", 3, NONE), now("b", 40, NONE)));

        assertEquals(List.of("Methods: 2"), english(() -> new DistributionTab(data).summary()));
    }

    public void testCumulativeSummary() {
        final ChartData data = complexity(List.of(now("a", 1, OK), now("b", 2, OK), now("c", 3, OK),
                now("d", 4, OK), now("e", 30, ERROR)), false);

        assertEquals(List.of("Median 3 · 90% are ≤ 30 · max. 30"), english(() -> new CumulativeTab(data).summary()));
    }

    public void testConcentrationSummary() {
        final ChartData data = complexity(List.of(now("a", 50, ERROR), now("b", 30, ERROR), now("c", 10, OK),
                now("d", 10, OK), now("e", 0, OK)), false);

        assertEquals(List.of("1 of 5 (20%) adds up to 50% of the total; 2 (40%) add up to 80%",
                "With value 0: 1"), english(() -> new ConcentrationTab(data, name -> true).summary()));
    }

    public void testChangesSummaryWithThresholds() {
        final ChartData data = complexity(List.of(
                both("same", 5.0, 5.0, OK, OK),
                both("up", 5.0, 12.0, OK, WARNING),
                both("big", 10.0, 30.0, OK, ERROR),
                both("new", null, 25.0, NONE, ERROR),
                both("gone", 7.0, null, OK, NONE)), true);

        assertEquals(List.of(
                "Methods: 5 · new: 1 · removed: 1",
                "OK 4 → 1 (-3) · Warning 0 → 1 (+1) · Error 0 → 2 (+2)",
                "Of the new ones, errors: 1 · warnings: 0"), english(() -> new ChangesTab(data, name -> true).summary()));
    }

    public void testChangesSummaryWithoutThresholds() {
        final ChartData data = new ChartData(MethodMetrics.LINES_OF_CODE, Direction.HIGHER_IS_WORSE, List.of(),
                true, List.of(both("a", 2.0, 4.0, NONE, NONE), both("b", 6.0, 6.0, NONE, NONE)));

        assertEquals(List.of("Methods: 2 · new: 0 · removed: 0", "Average 4 → 5 · median 2 → 4 · max. 6 → 6"),
                english(() -> new ChangesTab(data, name -> true).summary()));
    }

    private static ChartElement notCompared(String name, double value, Severity zone) {
        return new ChartElement(name, value, null, zone, NONE, null, true);
    }

    // As against a snapshot of the files changed since a reference: one method compared, which did not change, and two
    // of files the snapshot did not measure
    public void testChangesSummarySaysHowManyElementsAreNotCompared() {
        final List<ChartElement> elements = List.of(both("same", 25.0, 25.0, ERROR, ERROR),
                notCompared("a", 30.0, ERROR), notCompared("b", 12.0, WARNING));
        final ChangesTab zones = new ChangesTab(complexity(elements, true), name -> true);

        assertEquals(List.of("Methods: 1 · new: 0 · removed: 0", "OK 0 → 0 · Warning 0 → 0 · Error 1 → 1",
                "Elements not compared, left out of the counts: 2"), english(zones::summary));
        assertEquals(List.of("Métodos: 1 · nuevos: 0 · eliminados: 0", "Correcto 0 → 0 · Aviso 0 → 0 · Error 1 → 1",
                "Elementos sin comparar, fuera del recuento: 2"), spanish(zones::summary));
        assertTrue(zones.exportable());

        final ChangesTab statistics = new ChangesTab(new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                Direction.HIGHER_IS_WORSE, List.of(), true, elements.subList(0, 2)), name -> true);
        assertEquals(List.of("Methods: 1 · new: 0 · removed: 0", "Average 25 → 25 · median 25 → 25 · max. 25 → 25",
                "Elements not compared, left out of the counts: 1"), english(statistics::summary));
    }

    // As when the name filter of the table leaves only elements of files the snapshot did not measure: a chart of
    // zeros, and no element that worsened, would tell of a comparison there was not
    public void testChangesWithNoElementCompared() {
        final ChangesTab tab = new ChangesTab(complexity(List.of(notCompared("a", 30.0, ERROR)), true), name -> true);
        final var parent = Disposer.newDisposable();
        try {
            assertEquals(List.of("Methods: 0 · new: 0 · removed: 0", "Elements not compared, left out of the counts: 1"),
                    english(tab::summary));
            final JComponent content = english(() -> tab.build(parent));
            final List<String> texts = UIUtil.findComponentsOfType(content, JLabel.class).stream()
                    .map(JLabel::getText).toList();
            assertTrue(texts.toString(), texts.contains("None of these elements is part of the comparison"));
            assertFalse(texts.toString(), texts.contains("No element has worsened"));
            assertFalse(tab.exportable());
            assertNull(tab.export());
        } finally {
            Disposer.dispose(parent);
        }
    }

    private static ChartData paths(List<ChartElement> elements) {
        return new ChartData(MethodMetrics.NPATH_COMPLEXITY, Direction.HIGHER_IS_WORSE, List.of(), true, elements);
    }

    // The value NPath saturates at stands for any greater one, as the results table shows it
    public void testASaturatedValueIsShownAsMoreThanItInTheCumulativeTab() {
        final ChartData data = paths(List.of(now("a", 5, NONE), now("b", 1000, NONE), now("c", 1e9, NONE)));

        assertEquals(List.of("Median 1,000 · 90% are ≤ >10⁹ · max. >10⁹"),
                english(() -> new CumulativeTab(data).summary()));
        for (ValueScale scale : List.of(ValueScale.LINEAR, ValueScale.LOG)) {
            final Map<String, Object> spec = english(() -> EcdfSpec.build(data,
                    Ecdf.of(scale.apply(data).elements()), scale));
            final Map<?, ?> step = (Map<?, ?>) ((List<?>) spec.get("layers")).get(0);
            final List<?> tips = (List<?>) ((Map<?, ?>) step.get("data")).get("tip");
            assertTrue(tips.toString(), tips.get(2).toString().endsWith("1,000"));
            assertTrue(tips.toString(), tips.get(3).toString().endsWith(">10⁹"));
        }
    }

    public void testAChangeToASaturatedValueHasNoDelta() {
        final ChartData data = paths(List.of(both("a", 1000.0, 1e9, NONE, NONE), both("b", 6.0, 8.0, NONE, NONE)));
        final var parent = Disposer.newDisposable();
        try {
            final ChangesTab tab = new ChangesTab(data, name -> true);
            final JTable table = UIUtil.findComponentOfType(english(() -> tab.build(parent)), RankingTable.class);
            assertNotNull(table);

            assertEquals(List.of("1,000", ">10⁹", ""), List.of(table.getValueAt(0, 2), table.getValueAt(0, 3),
                    table.getValueAt(0, 4)));
            assertEquals(List.of("6", "8", "+2"), List.of(table.getValueAt(1, 2), table.getValueAt(1, 3),
                    table.getValueAt(1, 4)));
            final String stats = english(tab::summary).get(1);
            assertTrue(stats, stats.endsWith("max. 1,000 → >10⁹"));
        } finally {
            Disposer.dispose(parent);
        }
    }

    public void testEmptyDataShowsAMessage() {
        final ChartData data = complexity(List.of(new ChartElement("x", null, null, NONE, NONE)), false);
        final var parent = Disposer.newDisposable();
        try {
            final JComponent content = english(() -> new DistributionTab(data).build(parent));
            assertTrue(content instanceof JLabel);
            assertEquals("No values for this metric", ((JLabel) content).getText());
        } finally {
            Disposer.dispose(parent);
        }
    }

    public void testConcentrationWithEveryValueZero() {
        final ChartData data = complexity(List.of(now("a", 0, OK), now("b", 0, OK), now("c", 0, OK)), false);
        final var parent = Disposer.newDisposable();
        try {
            final JComponent content = english(() -> new ConcentrationTab(data, name -> true).build(parent));
            assertTrue(content instanceof JLabel);
            assertEquals("All values are 0 (3)", ((JLabel) content).getText());
            final JComponent spanish = StauLocale.withOverride(StauLocale.SPANISH,
                    () -> new ConcentrationTab(data, name -> true).build(parent));
            assertEquals("Todos los valores son 0 (3)", ((JLabel) spanish).getText());
            assertEquals(List.of(), new ConcentrationTab(data, name -> true).summary());
        } finally {
            Disposer.dispose(parent);
        }
    }

    public void testConcentrationWithoutValuesShowsEmptyMessage() {
        final ChartData data = complexity(List.of(new ChartElement("x", null, null, NONE, NONE)), false);
        final var parent = Disposer.newDisposable();
        try {
            final JComponent content = english(() -> new ConcentrationTab(data, name -> true).build(parent));
            assertTrue(content instanceof JLabel);
            assertEquals("No values for this metric", ((JLabel) content).getText());
        } finally {
            Disposer.dispose(parent);
        }
    }
}
