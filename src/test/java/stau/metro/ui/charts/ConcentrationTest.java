package stau.metro.ui.charts;

import junit.framework.TestCase;
import stau.metro.thresholds.Severity;
import stau.metro.ui.results.ChartElement;

import java.util.List;

public class ConcentrationTest extends TestCase {

    private static ChartElement element(String name, Double value, Severity zone) {
        return new ChartElement(name, value, null, zone, Severity.NONE);
    }

    public void testRowsWithSharesAndPareto() {
        final Concentration concentration = Concentration.of(List.of(
                element("D", 10.0, Severity.OK), element("B", 30.0, Severity.WARNING),
                element("A", 50.0, Severity.ERROR), element("C", 10.0, Severity.OK),
                element("E", 0.0, Severity.OK), element("F", null, Severity.NONE)));

        assertEquals(List.of("A", "B", "C", "D"), concentration.rows().stream().map(Concentration.Row::name).toList());
        assertEquals(List.of(0.5, 0.3, 0.1, 0.1),
                concentration.rows().stream().map(Concentration.Row::share).toList());
        assertEquals(1.0, concentration.rows().get(3).cumulative(), 1e-12);
        assertEquals(0.8, concentration.rows().get(1).cumulative(), 1e-12);
        assertEquals(Severity.ERROR, concentration.rows().get(0).zone());
        assertEquals(100.0, concentration.total(), 1e-12);
        assertEquals(1, concentration.zeroCount());
        assertEquals(5, concentration.valuedCount());
        assertEquals(1, concentration.elementsFor(0.5));
        assertEquals(2, concentration.elementsFor(0.8));
    }

    public void testAllZeros() {
        final Concentration concentration = Concentration.of(List.of(element("A", 0.0, Severity.NONE),
                element("B", 0.0, Severity.NONE)));

        assertTrue(concentration.rows().isEmpty());
        assertEquals(0.0, concentration.total());
        assertEquals(2, concentration.zeroCount());
        assertEquals(0, concentration.elementsFor(0.5));
    }
}
