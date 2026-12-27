package stau.metro.hotspots;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.baseline.Acceptance;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;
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
import java.util.Map;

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
        // not "+3", which reads as less than "+50%"
        assertEquals("3 over 0", english(() -> HotSpotTexts.excess(crossing(3, Side.ABOVE, 0))));
        assertEquals("3 sobre 0", spanish(() -> HotSpotTexts.excess(crossing(3, Side.ABOVE, 0))));
        assertEquals("∞", english(() -> HotSpotTexts.excess(crossing(Double.POSITIVE_INFINITY, Side.ABOVE, 20))));
    }

    public void testExplanationListsTheCrossings() {
        assertEquals("v(G) 23 > error 20 · NBD 4 > warning 3", english(() -> HotSpotTexts.explanation(hotSpot())));
        assertEquals("v(G) 23 > error 20 · NBD 4 > aviso 3", spanish(() -> HotSpotTexts.explanation(hotSpot())));
    }

    // In the Summary the first metric is in words, also after the counts of a package
    public void testTheExplanationOfARowHasItsFirstMetricInWords() {
        final HotSpotTexts.Explanation english = english(() -> HotSpotTexts.Explanation.of(hotSpot()));
        assertEquals("Cyclomatic 23 > error 20 · NBD 4 > warning 3", english.text());
        assertEquals("v(G) 23 > error 20 · NBD 4 > warning 3", english.abbreviated());
        final HotSpotTexts.Explanation spanish = spanish(() -> HotSpotTexts.Explanation.of(hotSpot()));
        assertEquals("Ciclomática 23 > error 20 · NBD 4 > aviso 3", spanish.text());

        // a class that is there only for its methods has no metric
        final HotSpotGroup context = new HotSpotGroup(MetricLevel.CLASS, "p.A", null, List.of(hotSpot()));
        final HotSpotEntry section =
                new HotSpotSection(MetricLevel.PACKAGE, "p", hotSpot(), List.of(context), 0, List.of());
        final HotSpotTexts.Explanation ofPackage = english(() -> HotSpotTexts.Explanation.of(section));
        assertEquals("inside: 1 · errors: 1 · Cyclomatic 23 > error 20 · NBD 4 > warning 3", ofPackage.text());
        final HotSpotTexts.Explanation ofMethods = english(() -> HotSpotTexts.Explanation.of(context));
        assertEquals("methods beyond thresholds: 1 · errors: 1", ofMethods.text());
    }

    // The tooltip of the Explanation of the Summary: a line for each metric, by its name, as the tooltip of a hint of
    // the editor names it
    public void testTheLinesOfAnExplanationNameEachMetric() {
        assertEquals(List.of("Cyclomatic Complexity 23, beyond the error threshold > 20",
                        "Nested Block Depth 4, beyond the warning threshold > 3"),
                english(() -> HotSpotTexts.explanationLines(hotSpot())));
        assertEquals(List.of("Complejidad ciclomática 23, rebasa el umbral de error > 20",
                        "Profundidad de bloques anidados 4, rebasa el umbral de aviso > 3"),
                spanish(() -> HotSpotTexts.explanationLines(hotSpot())));
        assertEquals("Cyclomatic Complexity ∞, beyond the error threshold > 20", english(() ->
                HotSpotTexts.namedCrossing(crossing(Double.POSITIVE_INFINITY, Side.ABOVE, 20))));
    }

    public void testTheLinesOfAnExplanationKeepTheAcceptances() {
        final HotSpot accepted = new HotSpot(MetricLevel.METHOD, "A.m()", hotSpot().crossings(), Change.NONE, Map.of(
                CC, new Acceptance(CC, "A.m()", 23, "Generated parser"),
                NESTING, new Acceptance(NESTING, "A.m()", 3.5, null)));

        assertEquals(List.of("Cyclomatic Complexity 23, beyond the error threshold > 20 (accepted: Generated parser)",
                        "Nested Block Depth 4, beyond the warning threshold > 3 (accepted at 3.50)"),
                english(() -> HotSpotTexts.explanationLines(accepted)));
    }

    // A class with methods beyond thresholds ends with their count; one listed only for them says how many are errors
    public void testTheLinesOfTheExplanationOfAClassCountItsMethods() {
        final HotSpot type = HotSpotFixture.type(MetricLevel.CLASS, "p.Big", 40);
        final List<HotSpot> methods = List.of(HotSpotFixture.method("p.Big.sign()", 30, Change.NONE),
                HotSpotFixture.method("p.Big.verify()", 12, Change.NONE));

        assertEquals(List.of("Cyclomatic Complexity 40, beyond the error threshold > 20",
                        "methods beyond thresholds: 2"),
                english(() -> HotSpotTexts.explanationLines(new HotSpotGroup(MetricLevel.CLASS, "p.Big", type,
                        methods))));
        assertEquals(List.of("Cyclomatic Complexity 40, beyond the error threshold > 20"),
                english(() -> HotSpotTexts.explanationLines(new HotSpotGroup(MetricLevel.CLASS, "p.Big", type,
                        List.of()))));
        assertEquals(List.of("methods beyond thresholds: 2 · errors: 1"),
                english(() -> HotSpotTexts.explanationLines(new HotSpotGroup(MetricLevel.CLASS, "p.Big", null,
                        methods))));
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

        assertEquals("Hot spots: 1 of 850 elements · errors: 1",
                english(() -> HotSpotTexts.globalLine(withoutSnapshot)));
        assertEquals("Puntos calientes: 1 de 850 elementos · errores: 1 · ya no son puntos calientes: 5",
                spanish(() -> HotSpotTexts.globalLine(withSnapshot)));
        assertEquals("No value is beyond a threshold · elements: 850",
                english(() -> HotSpotTexts.noHotSpots(withoutSnapshot)));
    }

    public void testNoHotSpotsKeepsTheResolvedCountWhenEveryHotSpotIsGone() {
        final HotSpotReport resolved = new HotSpotReport(List.of(), 850, true, true, 3);
        final HotSpotReport snapshotWithoutResolved = new HotSpotReport(List.of(), 850, true, true, 0);

        assertEquals("No value is beyond a threshold · elements: 850 · no longer hot spots: 3",
                english(() -> HotSpotTexts.noHotSpots(resolved)));
        assertEquals("Ningún valor rebasa un umbral · elementos: 850 · ya no son puntos calientes: 3",
                spanish(() -> HotSpotTexts.noHotSpots(resolved)));
        assertEquals("No value is beyond a threshold · elements: 850",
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
        assertEquals("methods beyond thresholds: 2 · errors: 1", english(() -> HotSpotTexts.methods(methods)));
        assertEquals("métodos fuera de umbral: 2 · errores: 1", spanish(() -> HotSpotTexts.methods(methods)));
        assertEquals("methods beyond thresholds: 1", english(() -> HotSpotTexts.methods(methods.subList(1, 2))));
    }

    public void testAccessibleNameOfAGroup() {
        final HotSpotGroup group = new HotSpotGroup(MetricLevel.CLASS, "p.Util", null, List.of(
                HotSpotFixture.method("p.Util.a()", 60, Change.NONE),
                HotSpotFixture.method("p.Util.b()", 11, Change.NONE)));
        assertEquals("p.Util, collapsed, methods beyond thresholds: 2",
                english(() -> HotSpotTexts.groupName("p.Util", false, group)));
        assertEquals("p.Util, expandido, métodos fuera de umbral: 2",
                spanish(() -> HotSpotTexts.groupName("p.Util", true, group)));
    }

    public void testNoThresholds() {
        final HotSpotReport all = new HotSpotReport(List.of(), 850, false, false, 0);

        assertEquals("The metrics of this profile have no thresholds, so there are no hot spots", english(() -> HotSpotTexts.noThresholds(all)));
    }

    public void testNotCalculated() {
        final HotSpotReport all = new HotSpotReport(List.of(), 850, false, true, true, false, 0);

        assertEquals("The metrics with thresholds were not calculated in this run. Calculate them again · elements: 850",
                english(() -> HotSpotTexts.notCalculated(all)));
        assertEquals("Las métricas con umbrales no se calcularon en esta ejecución. Vuelve a calcularlas"
                        + " · elementos: 850",
                spanish(() -> HotSpotTexts.notCalculated(all)));
    }

    public void testNotMeasured() {
        final HotSpotReport all = new HotSpotReport(List.of(), 850, false, true, false, false, 0);

        assertEquals("None of the metrics with thresholds got values in the measured scope · elements: 850",
                english(() -> HotSpotTexts.notMeasured(all)));
        assertEquals("Ninguna métrica con umbrales obtuvo valores en el ámbito medido · elementos: 850",
                spanish(() -> HotSpotTexts.notMeasured(all)));
    }

    // MTR-89: an accepted crossing says so, with its reason; one worse than accepted says what was accepted
    public void testAcceptedCrossings() {
        final HotSpot plain = hotSpot();
        final HotSpot accepted = new HotSpot(MetricLevel.METHOD, "A.m()", plain.crossings(), Change.NONE, Map.of(
                CC, new Acceptance(CC, "A.m()", 23, "Generated parser"),
                NESTING, new Acceptance(NESTING, "A.m()", 3.5, null)));
        final HotSpot worse = new HotSpot(MetricLevel.METHOD, "A.m()", plain.crossings(), Change.NONE,
                Map.of(CC, new Acceptance(CC, "A.m()", 21, null)));

        assertEquals("v(G) 23 > error 20 (accepted: Generated parser) · NBD 4 > warning 3 (accepted at 3.50)",
                english(() -> HotSpotTexts.explanation(accepted)));
        assertEquals("v(G) 23 > error 20 (aceptado: Generated parser) · NBD 4 > aviso 3 (aceptado con 3,50)",
                spanish(() -> HotSpotTexts.explanation(accepted)));
        assertEquals("v(G) 23 > error 20 (accepted at 21) · NBD 4 > warning 3",
                english(() -> HotSpotTexts.explanation(worse)));
        final HotSpot withoutReason = new HotSpot(MetricLevel.METHOD, "A.m()", List.of(plain.crossings().get(0)),
                Change.NONE, Map.of(CC, new Acceptance(CC, "A.m()", 30, null)));
        assertEquals("v(G) 23 > error 20 (accepted)", english(() -> HotSpotTexts.explanation(withoutReason)));
        assertEquals("v(G) 23 > error 20 (aceptado)", spanish(() -> HotSpotTexts.explanation(withoutReason)));
    }

    public void testTheAcceptedHotSpotsAreCounted() {
        final HotSpotReport hidden = new HotSpotReport(List.of(hotSpot()), 850, true, true, false, false, 0, 12,
                false);
        final HotSpotReport shown = new HotSpotReport(List.of(hotSpot()), 850, true, true, false, false, 0, 12,
                true);
        final HotSpotReport allHidden = new HotSpotReport(List.of(), 850, true, true, false, false, 0, 12, false);

        assertEquals("Hot spots: 1 of 850 elements · errors: 1 · accepted, hidden: 12",
                english(() -> HotSpotTexts.globalLine(hidden)));
        assertEquals("Puntos calientes: 1 de 850 elementos · errores: 1 · aceptados: 12",
                spanish(() -> HotSpotTexts.globalLine(shown)));
        assertEquals("No hot spots besides the accepted ones · elements: 850 · accepted, hidden: 12",
                english(() -> HotSpotTexts.noHotSpots(allHidden)));
        assertEquals("No hay puntos calientes aparte de los aceptados · elementos: 850 · aceptados, ocultos: 12",
                spanish(() -> HotSpotTexts.emptySummary(allHidden)));
    }
}
