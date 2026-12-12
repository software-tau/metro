package stau.metro.metrics;

import junit.framework.TestCase;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Every metric of golden/all-metric-values.txt has at least one value other than zero, so that a calculator which
 * always returns 0 cannot pass the golden test unnoticed.
 */
public class GoldenNonZeroTest extends TestCase {

    // metrics that cannot have a non-zero value over the fixture of AllMetricValuesGoldenTest, each with its reason
    private static final Set<String> EXCEPTIONS = Set.of(
            // a scope function counts only when it resolves to the standard library (kotlin.let...), which the light
            // fixture does not attach; KotlinIdiomsTest attaches it and covers the metric
            "Method method.scope-function-depth",
            // the coroutine risks count only calls that resolve to kotlinx.coroutines, which the fixture does not
            // attach; KotlinCoroutinesTest attaches stubs of it and covers the metrics
            "Method method.global-scope-uses", "Class class.global-scope-uses", "Package package.global-scope-uses",
            "Module module.global-scope-uses", "Project project.global-scope-uses",
            "Method method.run-blocking-calls", "Class class.run-blocking-calls", "Package package.run-blocking-calls",
            "Module module.run-blocking-calls", "Project project.run-blocking-calls",
            "Method method.async-without-await", "Class class.async-without-await",
            "Package package.async-without-await", "Module module.async-without-await",
            "Project project.async-without-await");

    public void testEveryMetricHasANonZeroRow() throws IOException {
        final Map<String, Boolean> nonZero = new TreeMap<>();
        try (InputStream in = getClass().getResourceAsStream("/golden/all-metric-values.txt")) {
            assertNotNull(in);
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                if (line.isBlank()) {
                    continue;
                }
                final String[] f = line.split("\t");
                final boolean isNonZero = Double.parseDouble(f[3]) != 0.0;
                nonZero.merge(f[0] + " " + f[1], isNonZero, Boolean::logicalOr);
            }
        }
        final Set<String> allZero = new TreeSet<>();
        nonZero.forEach((metric, value) -> {
            if (!value && !EXCEPTIONS.contains(metric)) {
                allZero.add(metric);
            }
        });
        assertTrue("Metrics whose golden rows are all zero: " + allZero, allZero.isEmpty());
    }
}
