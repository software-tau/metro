package stau.metro.ui.charts;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.catalog.Direction;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Source;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartElement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static stau.metro.thresholds.Severity.*;
import static stau.metro.ui.charts.SpecLookup.scale;

@SuppressWarnings("unchecked")
public class ZoneChangeSpecTest extends BasePlatformTestCase {

    private static ChartData data() {
        return new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                List.of(new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10, Source.REFERENCE),
                        new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE)), true,
                List.of(new ChartElement("a", 12.0, 5.0, WARNING, OK),
                        new ChartElement("b", 30.0, 25.0, ERROR, ERROR),
                        new ChartElement("c", 4.0, null, OK, NONE)));
    }

    private static Map<String, Object> build(Locale locale) {
        final ChartData data = data();
        return StauLocale.withOverride(locale, () ->
                ZoneChangeSpec.build(data, ChangeSummary.of(data.elements(), data.direction())));
    }

    public void testSixBarsWithCountsBeforeAndAfter() {
        final Map<String, Object> columns = (Map<String, Object>) build(Locale.ENGLISH).get("data");

        assertEquals(List.of("OK", "OK", "WARNING", "WARNING", "ERROR", "ERROR"), columns.get("zone"));
        assertEquals(List.of("SNAPSHOT", "NOW", "SNAPSHOT", "NOW", "SNAPSHOT", "NOW"), columns.get("period"));
        assertEquals(List.of(1, 1, 0, 1, 1, 1), columns.get("count"));
        assertEquals("Warning · Now: 1", ((List<Object>) columns.get("tip")).get(3));
    }

    public void testAFewErrorsBesideHundredsAreSeenAndNoneAreNot() {
        final List<ChartElement> elements = new ArrayList<>(Collections.nCopies(500,
                new ChartElement("ok", 4.0, 4.0, OK, OK)));
        elements.add(new ChartElement("bad", 30.0, 4.0, ERROR, OK));
        final ChartData data = new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE,
                data().limits(), true, elements);

        final Map<String, Object> columns = (Map<String, Object>) StauLocale.withOverride(Locale.ENGLISH, () ->
                ZoneChangeSpec.build(data, ChangeSummary.of(elements, data.direction()))).get("data");

        final List<Object> drawn = (List<Object>) columns.get("drawn");
        assertEquals(List.of("501", "500", "0", "0", "0", "1"), columns.get("label"));
        assertEquals(500.0, ((Number) drawn.get(1)).doubleValue());
        assertEquals(0.0, ((Number) drawn.get(4)).doubleValue());
        assertTrue(drawn.toString(), ((Number) drawn.get(5)).doubleValue() > 0.015 * 501);
    }

    public void testLegendAndAxisAreTranslated() {
        final Map<String, Object> spec = build(StauLocale.SPANISH);

        assertEquals(List.of("Antes", "Ahora"), scale(spec, "alpha").get("labels"));
        assertEquals(List.of("Correcto", "Aviso", "Error"), scale(spec, "x").get("labels"));
        assertEquals("Métodos", scale(spec, "y").get("name"));
    }

    public void testBreaksAreDoublesAndTheSpecCanBeDrawn() {
        final Map<String, Object> spec = build(Locale.ENGLISH);

        for (Object value : (List<Object>) scale(spec, "y").get("breaks")) {
            assertTrue("break " + value, value instanceof Double);
        }
        assertNull(PlotRenderer.validate(spec));
    }
}
