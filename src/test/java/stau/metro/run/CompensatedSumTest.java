package stau.metro.run;

import junit.framework.TestCase;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

public class CompensatedSumTest extends TestCase {

    private static double sum(List<Double> values) {
        final CompensatedSum sum = new CompensatedSum();
        values.forEach(sum::add);
        return sum.value();
    }

    private static double plainSum(List<Double> values) {
        double sum = 0.0;
        for (double value : values) {
            sum += value;
        }
        return sum;
    }

    public void testTheSumOfQuotientsDoesNotDependOnTheirOrder() {
        final Random random = new Random(20);
        int plainDiffers = 0;
        for (int size : new int[]{3, 20, 500, 20_000}) {
            for (int round = 0; round < 20; round++) {
                final List<Double> values = new ArrayList<>();
                for (int i = 0; i < size; i++) {
                    values.add((1 + random.nextInt(60)) / (double) (1 + random.nextInt(20)));
                }
                final double inOrder = sum(values);
                final double plainInOrder = plainSum(values);
                Collections.shuffle(values, random);
                assertEquals(size + " values", inOrder, sum(values), 0.0);
                if (plainInOrder != plainSum(values)) {
                    plainDiffers++;
                }
            }
        }
        assertTrue("the values do not tell a plain sum from this one", plainDiffers > 0);
    }

    public void testWholeNumbersAddUpExactly() {
        assertEquals(0.0, sum(List.of()));
        assertEquals(10.0, sum(List.of(1.0, 2.0, 3.0, 4.0)));
        assertEquals(2.0, sum(List.of(1.0, 1e100, 1.0, -1e100)));
    }

    public void testAnInfiniteValueMakesTheSumInfinite() {
        assertEquals(Double.POSITIVE_INFINITY, sum(List.of(1.0, Double.POSITIVE_INFINITY, 2.0)));
        assertEquals(Double.NEGATIVE_INFINITY, sum(List.of(Double.NEGATIVE_INFINITY, 2.0)));
        assertTrue(Double.isNaN(sum(List.of(Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY))));
    }
}
