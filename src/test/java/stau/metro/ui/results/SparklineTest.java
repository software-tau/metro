package stau.metro.ui.results;

import junit.framework.TestCase;

import java.awt.geom.Point2D;
import java.util.List;

public class SparklineTest extends TestCase {

    private static Point2D point(double x, double y) {
        return new Point2D.Double(x, y);
    }

    public void testTheLineGoesFromTheLowestValueAtTheBottomToTheHighestAtTheTop() {
        assertEquals(List.of(point(3, 13), point(28, 8), point(53, 3)),
                Sparkline.points(List.of(10, 15, 20), 56, 16, 3));
        assertEquals(List.of(point(3, 3), point(53, 13)), Sparkline.points(List.of(20, 10), 56, 16, 3));
    }

    public void testEqualValuesAreALineInTheMiddle() {
        assertEquals(List.of(point(3, 8), point(53, 8)), Sparkline.points(List.of(4, 4), 56, 16, 3));
    }
}
