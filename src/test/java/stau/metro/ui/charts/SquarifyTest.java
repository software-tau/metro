package stau.metro.ui.charts;

import junit.framework.TestCase;

public class SquarifyTest extends TestCase {

    private static final double[] PAPER = {6, 6, 4, 3, 2, 2, 1};
    private static final double TOLERANCE = 1e-9;

    private static void assertRect(double[] r, int item, double x, double y, double w, double h) {
        final String what = "item " + item;
        assertEquals(what + " x", x, r[4 * item], TOLERANCE);
        assertEquals(what + " y", y, r[4 * item + 1], TOLERANCE);
        assertEquals(what + " width", w, r[4 * item + 2], TOLERANCE);
        assertEquals(what + " height", h, r[4 * item + 3], TOLERANCE);
    }

    public void testTheExampleOfThePaper() {
        final double[] r = Squarify.layout(PAPER, 0, 0, 6, 4);
        assertRect(r, 0, 0, 0, 3, 2);
        assertRect(r, 1, 0, 2, 3, 2);
        assertRect(r, 2, 3, 0, 12.0 / 7, 7.0 / 3);
        assertRect(r, 3, 3 + 12.0 / 7, 0, 9.0 / 7, 7.0 / 3);
        assertRect(r, 4, 3, 7.0 / 3, 1.2, 5.0 / 3);
        assertRect(r, 5, 4.2, 7.0 / 3, 1.2, 5.0 / 3);
        assertRect(r, 6, 5.4, 7.0 / 3, 0.6, 5.0 / 3);
    }

    public void testTheOrderOfTheWeightsDoesNotChangeTheRectangleOfAnItem() {
        final double[] r = Squarify.layout(new double[]{1, 6, 2, 4, 6, 3, 2}, 0, 0, 6, 4);
        assertRect(r, 1, 0, 0, 3, 2);            // the first 6
        assertRect(r, 4, 0, 2, 3, 2);            // the second 6: ties go by index
        assertRect(r, 0, 5.4, 7.0 / 3, 0.6, 5.0 / 3);
    }

    public void testAreasAreProportionalToTheWeights() {
        final double[] r = Squarify.layout(PAPER, 0, 0, 600, 400);
        for (int i = 0; i < PAPER.length; i++) {
            assertEquals("item " + i, PAPER[i] / 24 * 240000, r[4 * i + 2] * r[4 * i + 3], 1e-6);
        }
    }

    public void testRectanglesStayInsideTheBoundsAndDoNotOverlap() {
        final double[] weights = {5, 3, 8, 1, 1, 13, 2, 21, 34};
        final double[] r = Squarify.layout(weights, 10, 20, 300, 200);
        double total = 0;
        for (int i = 0; i < weights.length; i++) {
            final double x = r[4 * i];
            final double y = r[4 * i + 1];
            final double w = r[4 * i + 2];
            final double h = r[4 * i + 3];
            assertTrue("item " + i, x >= 10 - TOLERANCE && x + w <= 310 + TOLERANCE);
            assertTrue("item " + i, y >= 20 - TOLERANCE && y + h <= 220 + TOLERANCE);
            total += w * h;
            for (int j = i + 1; j < weights.length; j++) {
                final double overlapX = Math.min(x + w, r[4 * j] + r[4 * j + 2]) - Math.max(x, r[4 * j]);
                final double overlapY = Math.min(y + h, r[4 * j + 1] + r[4 * j + 3]) - Math.max(y, r[4 * j + 1]);
                final double overlap = Math.max(0, overlapX) * Math.max(0, overlapY);
                assertTrue("items " + i + " and " + j, overlap <= 1e-6);
            }
        }
        assertEquals(60000, total, 1e-6);
    }

    public void testASingleItemFillsTheBounds() {
        assertRect(Squarify.layout(new double[]{7}, 10, 20, 300, 200), 0, 10, 20, 300, 200);
    }

    public void testZeroWeightsGetNoRectangle() {
        final double[] r = Squarify.layout(new double[]{0, 5, 0}, 0, 0, 100, 50);
        assertRect(r, 1, 0, 0, 100, 50);
        assertRect(r, 0, 0, 0, 0, 0);
        assertRect(r, 2, 0, 0, 0, 0);
        final double[] invalid = Squarify.layout(new double[]{-1, Double.NaN, 5}, 0, 0, 100, 50);
        assertRect(invalid, 0, 0, 0, 0, 0);
        assertRect(invalid, 1, 0, 0, 0, 0);
        assertRect(invalid, 2, 0, 0, 100, 50);
    }

    public void testNothingToLayOut() {
        assertEquals(0, Squarify.layout(new double[0], 0, 0, 100, 50).length);
        assertEquals(8, Squarify.layout(new double[]{0, 0}, 0, 0, 100, 50).length);
        for (double coordinate : Squarify.layout(new double[]{0, 0}, 0, 0, 100, 50)) {
            assertEquals(0.0, coordinate);
        }
        assertEquals(8, Squarify.layout(new double[]{3, 1}, 0, 0, 0, 50).length);
        for (double coordinate : Squarify.layout(new double[]{3, 1}, 0, 0, 0, 50)) {
            assertEquals(0.0, coordinate);
        }
    }

    public void testBetterAspectRatiosThanSlicing() {
        final double[] r = Squarify.layout(PAPER, 0, 0, 6, 4);
        double worst = 0;
        for (int i = 0; i < PAPER.length; i++) {
            final double w = r[4 * i + 2];
            final double h = r[4 * i + 3];
            worst = Math.max(worst, Math.max(w / h, h / w));
        }
        assertEquals(25.0 / 9, worst, TOLERANCE);
        final double sliced = 4 / (1.0 / 24 * 6);     // the item of weight 1 in a column of 0.25 x 4
        assertEquals(16.0, sliced, TOLERANCE);
        assertTrue(worst < sliced);
    }
}
