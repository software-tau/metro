package stau.metro.bench;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiManager;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import kotlin.Unit;
import org.jetbrains.annotations.NotNull;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunner;
import stau.metro.testutil.BackgroundRun;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/// Times the Kotlin side of a metrics run over a generated corpus of Kotlin files: the full profile, the dependency
/// map alone (what [stau.metro.metrics.kotlin.KotlinDependencyCollector] builds: `class.dependencies`) and the
/// class counts of the packages, modules and project (the contributions of `KotlinContributions#classCount`). Each
/// profile runs once to warm up and then three times, with the PSI caches dropped before every run; the report gives the
/// median and the extremes. The corpus is generated, so that it needs no download and is the same for every version
/// of the plugin: the files of `bench.pN`, each with classes, an interface, an enum, an object, nested and local
/// classes, and bodies full of literals, calls and lambdas.
///
/// Run with `./gradlew test -Pbenchmark=true --tests stau.metro.bench.KotlinMetricsBenchmark`. The report goes to
/// build/benchmark/kotlin-metrics-run.txt, and value-digests-kotlin.tsv has a digest of the values of every metric of
/// the full profile: an optimization must leave it unchanged.
public class KotlinMetricsBenchmark extends LightJavaCodeInsightFixtureTestCase {

    private static final int FILES = 30;
    private static final int PACKAGES = 5;
    private static final int WARMUP_RUNS = 1;
    private static final int MEASURED_RUNS = 3;
    private static final Path REPORT = Path.of("build", "benchmark", "kotlin-metrics-run.txt");
    // the class counts that KotlinContributions registers, by metric id
    private static final Pattern CLASS_COUNTS = Pattern.compile("(package|module|project)\\."
            + "(classes|abstract-classes|concrete-classes|enum-classes|annotation-classes|interfaces|"
            + "top-level-classes|top-level-interfaces|product-classes|anonymous-classes|root-classes|leaf-classes|"
            + "test-classes|test-cases)(-recursive)?");

    private final StringBuilder report = new StringBuilder();

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_21;
    }

    public void testKotlinProfiles() throws IOException {
        assertNotNull("Run with ./gradlew test -Pbenchmark=true --tests stau.metro.bench.KotlinMetricsBenchmark",
                System.getProperty("stau.benchmark.corpus"));
        // the jar that holds kotlin.Unit, as a library of the module, so that the standard library resolves
        final File stdlib = new File(PathManager.getJarPathForClass(Unit.class));
        PsiTestUtil.addLibrary(getTestRootDisposable(), getModule(), "kotlin-stdlib", stdlib.getParent(),
                stdlib.getName());
        int lines = 0;
        for (int i = 0; i < FILES; i++) {
            final String text = source(i);
            lines += (int) text.lines().count();
            myFixture.addFileToProject("bench/p" + (i % PACKAGES) + "/File" + i + ".kt", text);
        }

        final List<Metric> all = CatalogTestSupport.builtInMetrics().stream()
                .sorted(Comparator.comparing(Metric::getId))
                .toList();
        final List<Metric> dependencies = all.stream()
                .filter(metric -> metric.getId().equals("class.dependencies"))
                .toList();
        final List<Metric> classCounts = all.stream()
                .filter(metric -> CLASS_COUNTS.matcher(metric.getId()).matches())
                .toList();
        assertEquals("class.dependencies", 1, dependencies.size());

        line("Corpus: %d Kotlin files, %d lines, in %d packages (generated)", FILES, lines, PACKAGES);
        line("JVM: %s, max heap %d MB, %d processors", System.getProperty("java.vm.version"),
                Runtime.getRuntime().maxMemory() / (1024 * 1024), Runtime.getRuntime().availableProcessors());
        line("Runs per profile: %d warm-up, %d measured; PSI caches dropped before every run", WARMUP_RUNS,
                MEASURED_RUNS);
        line("");
        final MetricsRun values = new MetricsRun();
        measure("Full profile", all, values);
        measure("Dependency map (class.dependencies)", dependencies, new MetricsRun());
        measure("Class counts", classCounts, new MetricsRun());
        writeValueDigests(values);

        System.out.println(report);
        write(REPORT.getFileName().toString(), report);
    }

    private void measure(String name, List<Metric> metrics, MetricsRun lastRun) {
        for (int i = 0; i < WARMUP_RUNS; i++) {
            run(metrics, new MetricsRun());
        }
        final long[] millis = new long[MEASURED_RUNS];
        for (int i = 0; i < MEASURED_RUNS; i++) {
            millis[i] = run(metrics, i == MEASURED_RUNS - 1 ? lastRun : new MetricsRun());
        }
        final long[] sorted = millis.clone();
        Arrays.sort(sorted);
        line("%s (%d metrics): median %d ms, min %d ms, max %d ms; runs %s", name, metrics.size(),
                sorted[MEASURED_RUNS / 2], sorted[0], sorted[MEASURED_RUNS - 1], Arrays.toString(millis));
    }

    // One run of the metrics into `run`, with cold PSI caches, on a pooled thread under a progress indicator as a
    // background task does; returns its wall-clock time in milliseconds
    private long run(List<Metric> metrics, MetricsRun run) {
        WriteAction.run(() -> PsiManager.getInstance(getProject()).dropPsiCaches());
        System.gc();
        final MetricsProfile profile = BackgroundRun.enabledProfile("benchmark", metrics);
        final CompletableFuture<Long> future = new CompletableFuture<>();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                final long start = System.nanoTime();
                ProgressManager.getInstance().runProcess(
                        () -> new MetricsRunner(getProject(), new AnalysisScope(getProject()))
                                .calculateMetrics(profile, run),
                        new EmptyProgressIndicator());
                future.complete((System.nanoTime() - start) / 1_000_000);
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return PlatformTestUtil.waitForFuture(future, 3_600_000);
    }

    // The file `i` of the corpus: what it uses is the file before it and stdlib
    private static String source(int i) {
        final String pkg = "bench.p" + (i % PACKAGES);
        final int previous = Math.max(0, i - 1);
        final String other = "bench.p" + (previous % PACKAGES) + ".Service" + previous;
        final StringBuilder code = new StringBuilder();
        code.append("package ").append(pkg).append("\n\n");
        code.append("import ").append(other).append(" as Other\n");
        code.append("import kotlin.collections.mutableListOf\n\n");
        code.append("interface Shape").append(i).append(" {\n    fun area(): Double\n    val name: String\n}\n\n");
        code.append("enum class Color").append(i).append("(val rgb: Int) { RED(0xFF0000), GREEN(0x00FF00), BLUE(0x0000FF) }\n\n");
        code.append("object Registry").append(i).append(" {\n    val names = mutableListOf(\"a\", \"b\", \"c\")\n");
        code.append("    fun register(name: String): Boolean = names.add(name)\n}\n\n");
        code.append("/** A service with ").append(i).append(" as its number. */\n");
        code.append("open class Service").append(i).append("(val id: Int = ").append(i).append(") : Shape").append(i).append(" {\n");
        code.append("    override val name: String = \"service-").append(i).append("\"\n");
        code.append("    override fun area(): Double = id * 3.14159\n");
        code.append("    class Nested(val label: String, val weight: Double = 1.5)\n");
        code.append("    companion object { const val LIMIT = 100; fun create() = Service").append(i).append("() }\n");
        for (int m = 0; m < 4; m++) {
            code.append("    fun compute").append(m).append("(x: Int, y: Int, text: String = \"value-").append(m).append("\"): Int {\n");
            code.append("        val items = listOf(1, 2, 3, 4, 5, ").append(m).append(")\n");
            code.append("        var total = 0\n");
            code.append("        for (item in items) {\n");
            code.append("            if (item % 2 == 0) total += item * x else total -= item * y\n");
            code.append("            val label = \"item $item of $text with ${items.size} entries\"\n");
            code.append("            when (item) { 1 -> total += 10; 2 -> total += 20; 3 -> total += 30; else -> total += 40 }\n");
            code.append("            if (label.length > 'a'.code) { total++ } else { total-- }\n");
            code.append("        }\n");
            code.append("        val mapped = items.map { it * 2 }.filter { it > ").append(m).append(" }.sum()\n");
            code.append("        val nested = Nested(\"n$total\", 2.5)\n");
            code.append("        val local = object : Shape").append(i).append(" {\n");
            code.append("            override fun area() = 1.0 + ").append(m).append("\n");
            code.append("            override val name = \"local\"\n");
            code.append("        }\n");
            code.append("        println(\"result: $total $mapped ${nested.label} ${local.area()} \" + Registry").append(i).append(".names.size)\n");
            code.append("        return total + mapped + Color").append(i).append(".RED.rgb + LIMIT\n");
            code.append("    }\n");
        }
        code.append("    fun other(): Int {\n        class Helper(val v: Int)\n        return Helper(1).v + Other().id\n    }\n");
        code.append("}\n\n");
        code.append("fun top").append(i).append("(a: Int, b: Int): Int = Service").append(i).append(".create().compute0(a, b)\n");
        return code.toString();
    }

    // One line per metric: its id, how many values it has and a SHA-256 of them, so that two versions of the plugin
    // can be compared over the whole corpus by diffing the file
    private static void writeValueDigests(MetricsRun run) throws IOException {
        final List<String> digests = new ArrayList<>();
        for (MetricLevel level : MetricLevel.values()) {
            final MetricsResult result = run.getResults(level);
            for (Metric metric : result.getMetrics()) {
                final List<String> values = new ArrayList<>();
                for (String measured : result.getMeasuredObjects()) {
                    final MetricsResult.Fraction fraction = result.getFractionForMetric(metric, measured);
                    if (fraction != null) {
                        values.add(measured + '\t' + fraction.numerator() + '\t' + fraction.denominator());
                    }
                }
                values.sort(Comparator.naturalOrder());
                digests.add(metric.getId() + '\t' + values.size() + '\t' + sha256(String.join("\n", values)));
            }
        }
        digests.sort(Comparator.naturalOrder());
        write("value-digests-kotlin.tsv", String.join("\n", digests) + "\n");
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    private static void write(String name, CharSequence text) throws IOException {
        Files.createDirectories(REPORT.getParent());
        Files.writeString(REPORT.resolveSibling(name), text, StandardCharsets.UTF_8);
    }

    private void line(String format, Object... args) {
        report.append(String.format(Locale.ROOT, format, args)).append('\n');
    }
}
