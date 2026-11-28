package stau.metro.ui.results;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;
import stau.metro.hotspots.Change;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;
import stau.metro.testutil.HotSpotFixture;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

import java.util.List;

public class HotSpotTextsTest extends BasePlatformTestCase {

    private static final MetricDefinition CC = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private static final MetricDefinition NESTING = MethodMetrics.NESTING_DEPTH;

    private static HotSpot hotSpot() {
        return new HotSpot(MetricLevel.METHOD, "A.m()", List.of(
                new Crossing(CC, 23, new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE),
                        Severity.ERROR, 0.15),
                new Crossing(NESTING, 4, new Limit(Side.ABOVE, ThresholdLevel.WARNING, 3, Source.REFERENCE),
                        Severity.WARNING, 1.0 / 3)), Change.NEW);
    }

    // A crossing of v(G) whose excess is Crossing.excess(value, limit)
    private static Crossing crossing(double value, Side side, double limit) {
        final Limit crossed = new Limit(side, ThresholdLevel.ERROR, limit, Source.REFERENCE);
        return new Crossing(CC, value, crossed, Severity.ERROR, Crossing.excess(value, crossed));
    }

    public void testExcess() {
        assertEquals("+50%", english(() -> HotSpotTexts.excess(crossing(30, Side.ABOVE, 20))));
        assertEquals("+200%", english(() -> HotSpotTexts.excess(crossing(141, Side.ABOVE, 47))));
        assertEquals("-75%", english(() -> HotSpotTexts.excess(crossing(0.05, Side.BELOW, 0.2))));
        assertEquals("+3", english(() -> HotSpotTexts.excess(crossing(3, Side.ABOVE, 0))));
        assertEquals("∞", english(() -> HotSpotTexts.excess(crossing(Double.POSITIVE_INFINITY, Side.ABOVE, 20))));
    }

    public void testExplanationListsTheCrossings() {
        assertEquals("v(G) 23 > error 20 · NBD 4 > warning 3", english(() -> HotSpotTexts.explanation(hotSpot())));
        assertEquals("v(G) 23 > error 20 · NBD 4 > aviso 3", spanish(() -> HotSpotTexts.explanation(hotSpot())));
    }

    public void testInfiniteValue() {
        final Crossing infinite = new Crossing(CC, Double.POSITIVE_INFINITY,
                new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE), Severity.ERROR,
                Double.POSITIVE_INFINITY);

        assertEquals("v(G) ∞ > error 20", english(() -> HotSpotTexts.crossing(infinite)));
    }

    public void testMinusInfiniteValue() {
        final Crossing infinite = new Crossing(CC, Double.NEGATIVE_INFINITY,
                new Limit(Side.BELOW, ThresholdLevel.ERROR, 20, Source.REFERENCE), Severity.ERROR,
                Double.POSITIVE_INFINITY);

        assertEquals("v(G) -∞ < error 20", english(() -> HotSpotTexts.crossing(infinite)));
        assertEquals("v(G) -∞ < error 20", spanish(() -> HotSpotTexts.crossing(infinite)));
    }

    public void testGlobalLine() {
        final HotSpotReport withoutSnapshot = new HotSpotReport(List.of(hotSpot()), 850, true, false, 0);
        final HotSpotReport withSnapshot = new HotSpotReport(List.of(hotSpot()), 850, true, true, 5);

        assertEquals("Elements with problems: 1 of 850 · in error: 1",
                english(() -> HotSpotTexts.globalLine(withoutSnapshot)));
        assertEquals("Elementos con problemas: 1 de 850 · en error: 1 · ya no son puntos calientes: 5",
                spanish(() -> HotSpotTexts.globalLine(withSnapshot)));
        assertEquals("No value exceeds the thresholds · elements: 850",
                english(() -> HotSpotTexts.noHotSpots(withoutSnapshot)));
    }

    public void testNoHotSpotsKeepsTheResolvedCountWhenEveryHotSpotIsGone() {
        final HotSpotReport resolved = new HotSpotReport(List.of(), 850, true, true, 3);
        final HotSpotReport snapshotWithoutResolved = new HotSpotReport(List.of(), 850, true, true, 0);

        assertEquals("No value exceeds the thresholds · elements: 850 · no longer hot spots: 3",
                english(() -> HotSpotTexts.noHotSpots(resolved)));
        assertEquals("Ningún valor supera los umbrales · elementos: 850 · ya no son puntos calientes: 3",
                spanish(() -> HotSpotTexts.noHotSpots(resolved)));
        assertEquals("No value exceeds the thresholds · elements: 850",
                english(() -> HotSpotTexts.noHotSpots(snapshotWithoutResolved)));
    }

    public void testChangeAndLevelTexts() {
        assertEquals("", english(() -> HotSpotTexts.change(Change.NONE)));
        assertEquals("Nuevo", spanish(() -> HotSpotTexts.change(Change.NEW)));
        assertEquals("Worse", english(() -> HotSpotTexts.change(Change.WORSE)));
        assertEquals("method", english(() -> HotSpotTexts.level(MetricLevel.METHOD)));
    }

    public void testMethodsOfAGroup() {
        final List<HotSpot> methods = List.of(HotSpotFixture.method("p.U.a()", 60, Change.NONE),
                HotSpotFixture.method("p.U.b()", 11, Change.NONE));
        assertEquals("methods beyond thresholds: 2 · in error: 1", english(() -> HotSpotTexts.methods(methods)));
        assertEquals("métodos fuera de umbral: 2 · en error: 1", spanish(() -> HotSpotTexts.methods(methods)));
        assertEquals("methods beyond thresholds: 1", english(() -> HotSpotTexts.methods(methods.subList(1, 2))));
    }

    public void testAccessibleNameOfAGroup() {
        assertEquals("p.Util, collapsed, methods beyond thresholds: 2",
                english(() -> HotSpotTexts.groupName("p.Util", false, 2)));
        assertEquals("p.Util, expandido, métodos fuera de umbral: 2",
                spanish(() -> HotSpotTexts.groupName("p.Util", true, 2)));
    }

    public void testNoThresholds() {
        final HotSpotReport all = new HotSpotReport(List.of(), 850, false, false, 0);

        assertEquals("The metrics of this profile have no thresholds", english(() -> HotSpotTexts.noThresholds(all)));
    }

    public void testNotCalculated() {
        final HotSpotReport all = new HotSpotReport(List.of(), 850, false, true, true, false, 0);

        assertEquals("The metrics with thresholds were not calculated in this run; calculate again · elements: 850",
                english(() -> HotSpotTexts.notCalculated(all)));
        assertEquals("Las métricas con umbrales no se calcularon en esta ejecución; vuelve a calcular"
                        + " · elementos: 850",
                spanish(() -> HotSpotTexts.notCalculated(all)));
    }

    public void testNotMeasured() {
        final HotSpotReport all = new HotSpotReport(List.of(), 850, false, true, false, false, 0);

        assertEquals("None of the metrics with thresholds got values in the analyzed scope · elements: 850",
                english(() -> HotSpotTexts.notMeasured(all)));
        assertEquals("Ninguna métrica con umbrales obtuvo valores en el ámbito analizado · elementos: 850",
                spanish(() -> HotSpotTexts.notMeasured(all)));
    }
}
