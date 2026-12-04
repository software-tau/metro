package stau.metro.metrics.complexity;

import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// `method.mi`, `class.mi-avg` and `class.mi-min` of Java methods: the normalized maintainability index
/// `MAX(0, (171 - 5.2 ln V - 0.23 G - 16.2 ln LOC) × 100 / 171)`, first with Halstead volumes, complexities and lines
/// given by hand, then over methods whose three measures the plugin gives.
public class MaintainabilityIndexTest extends MetricTestCase {

    private static final double DELTA = 1e-9;

    private static final String CODE = """
            class Code {
                int a, b;
                int trivial() { return a; }
                abstract static class Inner { abstract void none(); }
                int complex(int n) {
                    int total = 0;
                    for (int i = 0; i < n; i++) {
                        if (i % 2 == 0 && a > 0) {
                            total += i * a;
                        } else if (i % 3 == 0 || b > 0) {
                            total -= i * b;
                        } else {
                            switch (i % 5) {
                                case 0: total += 5; break;
                                case 1: total += 7; break;
                                case 2: total *= 2; break;
                                default: total--;
                            }
                        }
                        while (total > 1000) {
                            total = total / 2 + (a > b ? a : b);
                        }
                    }
                    try {
                        total = Math.addExact(total, a * b);
                    } catch (ArithmeticException e) {
                        total = Integer.MAX_VALUE;
                    }
                    return total > 0 ? total : -total;
                }
            }
            """;

    // ---------------------------------------------------------------- the formula

    // (171 - 5.2 ln 100 - 0.23 × 5 - 16.2 ln 20) × 100 / 171 = (171 - 23.94689 - 1.15 - 48.53086) × 100 / 171
    public void testTheFormulaWithKnownValues() {
        assertEquals(56.94283754461242, MaintainabilityIndex.of(100, 5, 20), DELTA);
        assertEquals(45.42706138383975, MaintainabilityIndex.of(1000, 10, 30), DELTA);
    }

    // a volume of 0 (a method without tokens) has a logarithm of 0, as one of 1: (171 - 0.23) × 100 / 171
    public void testAVolumeBelowOneCountsAsOne() {
        assertEquals(99.86549707602339, MaintainabilityIndex.of(0, 1, 1), DELTA);
        assertEquals(MaintainabilityIndex.of(1, 1, 1), MaintainabilityIndex.of(0.5, 1, 1), DELTA);
    }

    public void testTheIndexIsNeverNegative() {
        assertEquals(0.0, MaintainabilityIndex.of(1e9, 1000, 10_000), DELTA);
    }

    // ---------------------------------------------------------------- the methods

    private double value(Metric metric, Map<String, Double> values, String key) {
        final Double value = values.get(key);
        assertNotNull(metric.getId() + ": no row " + key + " in " + values, value);
        return value;
    }

    // the index of each method is the formula over its Halstead volume, its cyclomatic complexity and its lines
    public void testTheIndexOfAMethodIsTheFormulaOverItsMeasures() {
        final var files = addClasses(CODE);
        final Map<String, Double> index = calculate(MethodMetrics.MAINTAINABILITY_INDEX, files);
        final Map<String, Double> volume = calculate(MethodMetrics.HALSTEAD_VOLUME, files);
        final Map<String, Double> complexity = calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, files);
        final Map<String, Double> lines = calculate(MethodMetrics.LINES_OF_CODE, files);
        for (final String method : List.of("Code.trivial", "Code.complex")) {
            assertEquals(method, MaintainabilityIndex.of(value(MethodMetrics.HALSTEAD_VOLUME, volume, method),
                            (int) value(MethodMetrics.CYCLOMATIC_COMPLEXITY, complexity, method),
                            (int) value(MethodMetrics.LINES_OF_CODE, lines, method)),
                    value(MethodMetrics.MAINTAINABILITY_INDEX, index, method), DELTA);
        }
        assertFalse(index.toString(), index.containsKey("Code.Inner.none"));
    }

    // the check of the card: a trivial method is close to 100, a long and complex one low
    public void testATrivialMethodScoresHighAndAComplexOneLow() {
        final Map<String, Double> index = calculate(MethodMetrics.MAINTAINABILITY_INDEX, CODE);
        assertTrue(index.toString(), index.get("Code.trivial") > 85);
        assertTrue(index.toString(), index.get("Code.complex") < 50);
    }

    public void testTheClassHasTheMeanAndTheLowestOfItsMethods() {
        final var files = addClasses(CODE);
        final Map<String, Double> index = calculate(MethodMetrics.MAINTAINABILITY_INDEX, files);
        final double trivial = index.get("Code.trivial");
        final double complex = index.get("Code.complex");
        assertEquals((trivial + complex) / 2, calculate(ClassMetrics.AVERAGE_MAINTAINABILITY_INDEX, files).get("Code"),
                DELTA);
        assertEquals(complex, calculate(ClassMetrics.MINIMUM_MAINTAINABILITY_INDEX, files).get("Code"), DELTA);
        // a class without a method with a body has no value
        assertFalse(calculate(ClassMetrics.MINIMUM_MAINTAINABILITY_INDEX, files).containsKey("Code.Inner"));
        assertFalse(calculate(ClassMetrics.AVERAGE_MAINTAINABILITY_INDEX, files).containsKey("Code.Inner"));
    }
}
