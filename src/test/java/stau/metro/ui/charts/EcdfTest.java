package stau.metro.ui.charts;

import junit.framework.TestCase;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;
import stau.metro.ui.results.ChartElement;

import java.util.ArrayList;
import java.util.List;

public class EcdfTest extends TestCase {

    private static List<ChartElement> values(double... values) {
        final List<ChartElement> elements = new ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            elements.add(new ChartElement("e" + i, values[i], null, Severity.NONE, Severity.NONE));
        }
        return elements;
    }

    private static List<ChartElement> oneToTen() {
        return values(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
    }

    public void testNoValues() {
        assertNull(Ecdf.of(List.of(new ChartElement("x", null, 1.0, Severity.NONE, Severity.NONE))));
    }

    public void testOneStepPerDistinctValue() {
        final Ecdf ecdf = Ecdf.of(values(2, 1, 4, 2));

        assertEquals(List.of(new Ecdf.Point(1, 25), new Ecdf.Point(2, 75), new Ecdf.Point(4, 100)), ecdf.points());
        assertEquals(4, ecdf.count());
        assertEquals(4.0, ecdf.max());
    }

    public void testNearestRankQuantiles() {
        final Ecdf ecdf = Ecdf.of(oneToTen());

        assertEquals(5.0, ecdf.quantile(0.5));
        assertEquals(9.0, ecdf.quantile(0.9));
        assertEquals(1.0, ecdf.quantile(0));
        assertEquals(10.0, ecdf.quantile(1));
    }

    public void testPercentLeftOfLimits() {
        final Ecdf ecdf = Ecdf.of(oneToTen());

        assertEquals(70.0,
                ecdf.percentLeftOf(new Limit(Side.ABOVE, ThresholdLevel.WARNING, 7, Source.REFERENCE)), 1e-9);
        assertEquals(20.0,
                ecdf.percentLeftOf(new Limit(Side.BELOW, ThresholdLevel.WARNING, 3, Source.REFERENCE)), 1e-9);
        assertEquals(0.0, ecdf.percentAtMost(0.5), 1e-9);
        assertEquals(100.0, ecdf.percentBelow(11), 1e-9);
    }

    public void testManyDistinctValuesAreReduced() {
        final double[] many = new double[10_000];
        for (int i = 0; i < many.length; i++) {
            many[i] = i;
        }

        final List<Ecdf.Point> points = Ecdf.of(values(many)).points();

        assertTrue(points.size() <= Ecdf.MAX_POINTS);
        assertEquals(0.0, points.get(0).value());
        assertEquals(9999.0, points.get(points.size() - 1).value());
        assertEquals(100.0, points.get(points.size() - 1).percent(), 1e-9);
    }
}
