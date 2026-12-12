package stau.metro.bench;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiManager;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunner;
import stau.metro.testutil.BackgroundRun;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/// Times the Java calculations that used to repeat work, each over a generated class made to show it:
///
/// - the NPath complexity of a generated lexer: a method with a `switch` of [#CASES] groups of labels, and a method
///   with a condition of [#OPERANDS] operands joined by `&&`, which looked up each part of the tree in a linear
///   scan;
/// - the four cohesion metrics (TCC, LCC, LCOM-HS and LCOM4) of a class with [#FIELDS] fields and [#METHODS] methods
///   that refer to many of them, each of which walked the bodies and resolved every reference on its own.
///
/// Each run is a profile with only those metrics over the one file, after a warm-up run, with the PSI caches dropped
/// before each, as in [HalsteadRunBenchmark]. It reports the CPU time of the thread that runs the metrics, the median
/// of [#MEASURED_RUNS], and a digest of the values, to compare two versions of the plugin: the digests must be equal.
///
/// Run with `./gradlew test -Pbenchmark=true --tests stau.metro.bench.RepeatedCalculationsBenchmark`.
public class RepeatedCalculationsBenchmark extends LightJavaCodeInsightFixtureTestCase {

    private static final int CASES = 20_000;
    private static final int OPERANDS = 5_000;
    private static final int FIELDS = 300;
    private static final int METHODS = 600;
    private static final int MEASURED_RUNS = 3;

    public void testNPathOfAGeneratedLexer() {
        myFixture.addClass(lexer());
        measure("NPath of a switch of " + CASES + " groups and a chain of " + OPERANDS + " operands",
                Set.of("method.npath", "class.npath-max"));
    }

    public void testCohesionOfAWideClass() {
        myFixture.addClass(wideClass());
        measure("TCC, LCC, LCOM-HS and LCOM4 of a class of " + METHODS + " methods and " + FIELDS + " fields",
                Set.of("class.tcc", "class.lcc", "class.lcom-hs", "class.lcom"));
    }

    private void measure(String title, Set<String> ids) {
        final List<Metric> metrics = CatalogTestSupport.builtInMetrics().stream()
                .filter(metric -> ids.contains(metric.getId())).sorted(Comparator.comparing(Metric::getId)).toList();
        assertEquals(ids.size(), metrics.size());
        run(metrics);   // warm-up
        final List<Long> cpu = new ArrayList<>();
        String digest = null;
        for (int i = 0; i < MEASURED_RUNS; i++) {
            final MetricsRun[] result = new MetricsRun[1];
            cpu.add(run(metrics, result));
            final String current = digest(result[0]);
            assertTrue("the values changed between runs", digest == null || digest.equals(current));
            digest = current;
        }
        cpu.sort(Comparator.naturalOrder());
        System.out.printf(Locale.ROOT, "%s: median CPU %d ms (fastest %d, slowest %d)%n  values: %s%n", title,
                cpu.get(MEASURED_RUNS / 2), cpu.get(0), cpu.get(MEASURED_RUNS - 1), digest);
    }

    private long run(List<Metric> metrics) {
        return run(metrics, new MetricsRun[1]);
    }

    // the CPU milliseconds of the run, on a pooled thread under a progress indicator, as the plugin runs it
    private long run(List<Metric> metrics, MetricsRun[] result) {
        WriteAction.run(() -> PsiManager.getInstance(getProject()).dropPsiCaches());
        System.gc();
        final MetricsRun run = new MetricsRun();
        result[0] = run;
        final CompletableFuture<Long> future = new CompletableFuture<>();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                final ThreadMXBean threads = ManagementFactory.getThreadMXBean();
                final long start = threads.getCurrentThreadCpuTime();
                ProgressManager.getInstance().runProcess(
                        () -> new MetricsRunner(getProject(), new AnalysisScope(getProject())).calculateMetrics(
                                MetricsRunner.enabledMetrics(BackgroundRun.enabledProfile("repeated", metrics)), run),
                        new EmptyProgressIndicator());
                future.complete((threads.getCurrentThreadCpuTime() - start) / 1_000_000);
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return PlatformTestUtil.waitForFuture(future, 3_600_000);
    }

    // the metric ids with the values they gave, as "id=value" in order: short enough to read and to compare
    private static String digest(MetricsRun run) {
        final List<String> values = new ArrayList<>();
        for (MetricLevel level : MetricLevel.values()) {
            final MetricsResult result = run.getResults(level);
            for (Metric metric : result.getMetrics()) {
                for (String measured : result.getMeasuredObjects()) {
                    final MetricsResult.Fraction fraction = result.getFractionForMetric(metric, measured);
                    if (fraction != null) {
                        values.add(metric.getId() + " " + measured + "=" + fraction.numerator() + "/"
                                + fraction.denominator());
                    }
                }
            }
        }
        values.sort(Comparator.naturalOrder());
        return String.join("; ", values);
    }

    private static String lexer() {
        final StringBuilder code = new StringBuilder("public class Lexer {\n    int a, b;\n    void x() {}\n");
        code.append("    int lex(int c) {\n        switch (c) {\n");
        for (int i = 0; i < CASES; i++) {
            switch (i % 3) {
                case 0 -> code.append("            case ").append(i).append(": if (a > ").append(i)
                        .append(") x(); break;\n");
                case 1 -> code.append("            case ").append(i).append(": case ").append(i + CASES)
                        .append(": x(); break;\n");
                default -> code.append("            case ").append(i).append(": x();\n");   // falls through
            }
        }
        code.append("            default: return 0;\n        }\n        return 1;\n    }\n");
        code.append("    boolean test(int n) {\n        if (n > 0");
        for (int i = 1; i < OPERANDS; i++) {
            code.append(" && n != ").append(i);
        }
        code.append(") return true;\n        return false;\n    }\n}\n");
        return code.toString();
    }

    // METHODS methods, each reading eight fields, writing one, calling two others, and with a lambda and an
    // anonymous class that read some more
    private static String wideClass() {
        final StringBuilder code = new StringBuilder("public class Wide {\n");
        for (int f = 0; f < FIELDS; f++) {
            code.append("    int f").append(f).append(";\n");
        }
        for (int m = 0; m < METHODS; m++) {
            code.append("    public int m").append(m).append("() {\n        int sum = 0;\n");
            for (int k = 0; k < 8; k++) {
                code.append("        sum += f").append((m * 7 + k * 13) % FIELDS).append(";\n");
            }
            code.append("        f").append((m * 5) % FIELDS).append(" = sum;\n");
            code.append("        sum += m").append((m + 1) % METHODS).append(" () + m").append((m + 17) % METHODS)
                    .append("();\n");
            code.append("        Runnable r = () -> f").append((m * 3) % FIELDS).append("++;\n");
            code.append("        new Object() { int g() { return f").append((m * 11) % FIELDS)
                    .append(" + m").append((m + 5) % METHODS).append("(); } };\n");
            code.append("        return sum;\n    }\n");
        }
        code.append("}\n");
        return code.toString();
    }
}
