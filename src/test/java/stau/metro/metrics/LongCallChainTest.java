package stau.metro.metrics;

import com.intellij.analysis.AnalysisScope;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.LoggedErrors;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/// Generated code with a chain of 20,000 calls, `new StringBuilder().append(0).append(1)...`, three levels of PSI deep
/// per call: a walk with Java recursion overflows the stack on it, and the metric that does so loses the file. Every
/// metric gets its values for that code, as for the same code with a short chain, on a pooled thread as in a real run.
///
/// The calls are of a library method: the times a method of the project is called are found by a reference search,
/// which on a chain this deep takes the platform minutes. Resolving the calls is what takes most of the time of the
/// test (the platform walks up to the file for each), so the run leaves out all Halstead measures but the length.
public class LongCallChainTest extends LightJavaCodeInsightFixtureTestCase {

    private static final int LINKS = 20_000;

    private static String chainClass(String name, int links) {
        final StringBuilder chain = new StringBuilder("new StringBuilder()");
        for (int i = 0; i < links; i++) {
            chain.append(".append(").append(i).append(')');
        }
        return "package p;\npublic class " + name + " {\n    String build() {\n        return " + chain
                + ".toString();\n    }\n}\n";
    }

    private static Set<String> metricsWithValue(MetricsRun run, MetricLevel level, String measured) {
        final MetricsResult result = run.getResults(level);
        return Arrays.stream(result.getMetrics())
                .filter(metric -> result.getFractionForMetric(metric, measured) != null)
                .map(Metric::getId)
                .collect(Collectors.toSet());
    }

    private static double value(MetricsRun run, MetricLevel level, String metricId, String measured) {
        final MetricsResult result = run.getResults(level);
        final Metric metric = Arrays.stream(result.getMetrics())
                .filter(m -> m.getId().equals(metricId))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No values of " + metricId));
        final Double value = result.getValueForMetric(metric, measured);
        assertNotNull(metricId + " of " + measured, value);
        return value;
    }

    public void testEveryMetricHasItsValuesForAChainOfTwentyThousandCalls() {
        myFixture.addClass(chainClass("Short", 2));
        myFixture.addClass(chainClass("Long", LINKS));
        // the Halstead measures of a level share one walk: one of them is enough, and each walk resolves every call
        final List<Metric> metrics = CatalogTestSupport.builtInMetrics().stream()
                .filter(metric -> !metric.getId().contains(".halstead-") || metric.getId().endsWith(".halstead-length"))
                .toList();
        final MetricsRun[] run = new MetricsRun[1];

        final LoggedErrors.Logged logged = LoggedErrors.capture(() -> run[0] = BackgroundRun.calculate(getProject(),
                new AnalysisScope(getProject()), BackgroundRun.enabledProfile("chain", metrics), 600_000));

        assertEquals(List.of(), logged.errors());
        assertEquals(Set.of(), run[0].getPartialMetrics());
        final Set<String> methodMetrics = metricsWithValue(run[0], MetricLevel.METHOD, "p.Short.build()");
        assertFalse(methodMetrics.isEmpty());
        assertEquals(methodMetrics, metricsWithValue(run[0], MetricLevel.METHOD, "p.Long.build()"));
        final Set<String> classMetrics = metricsWithValue(run[0], MetricLevel.CLASS, "p.Short");
        assertFalse(classMetrics.isEmpty());
        assertEquals(classMetrics, metricsWithValue(run[0], MetricLevel.CLASS, "p.Long"));
        // every call, the new and toString included, and every argument
        assertEquals(LINKS + 2.0, value(run[0], MetricLevel.METHOD, "method.method-calls", "p.Long.build()"));
        assertEquals(2.0 * LINKS + 2.0, value(run[0], MetricLevel.METHOD, "method.expressions", "p.Long.build()"));
        // nothing nests
        assertEquals(0.0, value(run[0], MetricLevel.METHOD, "method.cognitive-complexity", "p.Long.build()"));
        assertEquals(0.0, value(run[0], MetricLevel.METHOD, "method.nbd", "p.Long.build()"));
    }

    public void testTheCognitiveAggregatesWalkAChainInAStaticFieldInitializer() {
        final StringBuilder chain = new StringBuilder("new StringBuilder()");
        for (int i = 0; i < LINKS; i++) {
            chain.append(".append(").append(i).append(')');
        }
        myFixture.addClass("package p;\npublic class Init {\n    static final String TEXT = " + chain
                + ".toString();\n    int f(boolean b) {\n        return b ? 1 : 2;\n    }\n}\n");
        final List<Metric> metrics = CatalogTestSupport.builtInMetrics().stream()
                .filter(metric -> metric.getId().endsWith(".cognitive-total") || metric.getId().endsWith(".cognitive-avg")
                        || metric.getId().endsWith(".cognitive-max"))
                .toList();
        assertFalse(metrics.isEmpty());
        final MetricsRun[] run = new MetricsRun[1];

        final LoggedErrors.Logged logged = LoggedErrors.capture(() -> run[0] = BackgroundRun.calculate(getProject(),
                new AnalysisScope(getProject()), BackgroundRun.enabledProfile("init", metrics), 600_000));

        assertEquals(List.of(), logged.errors());
        assertEquals(Set.of(), run[0].getPartialMetrics());
        assertEquals(1.0, value(run[0], MetricLevel.PROJECT, "project.cognitive-total", "project"));
        assertEquals(1.0, value(run[0], MetricLevel.PROJECT, "project.cognitive-max", "project"));
        assertEquals(1.0, value(run[0], MetricLevel.PROJECT, "project.cognitive-avg", "project"));
    }
}
