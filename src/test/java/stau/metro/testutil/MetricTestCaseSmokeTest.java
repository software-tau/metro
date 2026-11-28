package stau.metro.testutil;


import stau.metro.metrics.methods.MethodMetrics;

import java.util.Map;

public class MetricTestCaseSmokeTest extends MetricTestCase {

    public void testLinesOfCodePerMethod() {
        final Map<String, Double> values = calculate(MethodMetrics.LINES_OF_CODE,
                """
                class A {
                    void m() {
                        int x = 1;
                    }
                }
                """);
        assertEquals(3.0, values.get("A.m"));
    }
}
