package stau.metro.treemap;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class TreemapTest {

    private static final Treemap.Rect BOUNDS = new Treemap.Rect(10, 20, 600, 400);
    private static final double DELTA = 1e-6;

    @Test
    public void theExampleOfThePaperHasItsRectangles() {
        final List<Treemap.Rect> rects = Treemap.layout(new double[]{6, 6, 4, 3, 2, 2, 1},
                new Treemap.Rect(0, 0, 6, 4));

        assertRect(0, 0, 3, 2, rects.get(0));
        assertRect(0, 2, 3, 2, rects.get(1));
        assertRect(3, 0, 12 / 7.0, 7 / 3.0, rects.get(2));
        assertRect(3 + 12 / 7.0, 0, 9 / 7.0, 7 / 3.0, rects.get(3));
        assertRect(3, 7 / 3.0, 1.2, 5 / 3.0, rects.get(4));
        assertRect(4.2, 7 / 3.0, 1.2, 5 / 3.0, rects.get(5));
        assertRect(5.4, 7 / 3.0, 0.6, 5 / 3.0, rects.get(6));
        // the item of weight 1 in a column of the whole height would be of 16
        assertEquals(25 / 9.0, rects.stream()
                .mapToDouble(rect -> Math.max(rect.width() / rect.height(), rect.height() / rect.width()))
                .max().orElseThrow(), DELTA);
    }

    @Test
    public void theOrderOfTheWeightsDoesNotChangeTheRectangleOfAnItem() {
        final List<Treemap.Rect> rects = Treemap.layout(new double[]{1, 6, 2, 4, 6, 3, 2},
                new Treemap.Rect(0, 0, 6, 4));

        assertRect(0, 0, 3, 2, rects.get(1));            // the first 6
        assertRect(0, 2, 3, 2, rects.get(4));            // the second 6: ties go by index
        assertRect(5.4, 7 / 3.0, 0.6, 5 / 3.0, rects.get(0));
    }

    @Test
    public void theAreasAreProportionalAndFillTheBoundsWithoutOverlaps() {
        final Random random = new Random(7);
        for (int size : new int[]{1, 2, 3, 10, 200}) {
            // from one line to a hundred thousand, as the classes of a project
            final double[] weights = random.doubles(size).map(value -> -Math.rint(Math.pow(10, 5 * value)) - 1)
                    .sorted().map(value -> -value).toArray();
            final double total = Arrays.stream(weights).sum();

            final List<Treemap.Rect> rects = Treemap.layout(weights, BOUNDS);

            assertEquals(size, rects.size());
            for (int i = 0; i < size; i++) {
                final Treemap.Rect rect = rects.get(i);
                assertEquals(BOUNDS.width() * BOUNDS.height() * weights[i] / total, rect.width() * rect.height(), 1e-3);
                assertTrue(rect.toString(), rect.x() >= BOUNDS.x() - DELTA && rect.y() >= BOUNDS.y() - DELTA
                        && rect.x() + rect.width() <= BOUNDS.x() + BOUNDS.width() + DELTA
                        && rect.y() + rect.height() <= BOUNDS.y() + BOUNDS.height() + DELTA);
                for (int j = 0; j < i; j++) {
                    assertTrue(rect + " " + rects.get(j), overlap(rect, rects.get(j)) < DELTA);
                }
            }
        }
    }

    @Test
    public void aSingleItemFillsTheBounds() {
        assertRect(10, 20, 600, 400, Treemap.layout(new double[]{7}, BOUNDS).getFirst());
    }

    @Test
    public void anItemWithoutAWeightHasNoArea() {
        final List<Treemap.Rect> rects = Treemap.layout(new double[]{0, -1, 5, Double.NaN}, BOUNDS);

        assertEquals(List.of(false, false, true, false), rects.stream().map(Treemap.Rect::hasArea).toList());
        assertRect(10, 20, 600, 400, rects.get(2));
    }

    @Test
    public void nothingIsLaidOutWithoutWeightsOrWithoutRoom() {
        assertEquals(List.of(), Treemap.layout(new double[0], BOUNDS));
        for (final Treemap.Rect none : List.of(new Treemap.Rect(0, 0, 0, 5), new Treemap.Rect(0, 0, 5, -1))) {
            assertEquals(List.of(false, false),
                    Treemap.layout(new double[]{3, 1}, none).stream().map(Treemap.Rect::hasArea).toList());
        }
        assertEquals(List.of(false, false),
                Treemap.layout(new double[]{0, 0}, BOUNDS).stream().map(Treemap.Rect::hasArea).toList());
    }

    private static double overlap(final Treemap.Rect a, final Treemap.Rect b) {
        return Math.max(0, Math.min(a.x() + a.width(), b.x() + b.width()) - Math.max(a.x(), b.x()))
                * Math.max(0, Math.min(a.y() + a.height(), b.y() + b.height()) - Math.max(a.y(), b.y()));
    }

    private static void assertRect(final double x, final double y, final double width, final double height,
                                   final Treemap.Rect rect) {
        assertEquals(x, rect.x(), DELTA);
        assertEquals(y, rect.y(), DELTA);
        assertEquals(width, rect.width(), DELTA);
        assertEquals(height, rect.height(), DELTA);
    }
}
