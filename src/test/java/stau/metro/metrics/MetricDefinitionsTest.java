package stau.metro.metrics;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.util.ThrowableRunnable;
import junit.framework.Test;
import junit.framework.TestSuite;
import org.jetbrains.annotations.NotNull;
import stau.metro.breakdown.KeptCouplings;
import stau.metro.core.Metric;
import stau.metro.core.MetricProvider;
import stau.metro.metrics.kotlin.KotlinFixtures;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.KeptCycles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/// The values of the metrics against their definition: each directory of `src/test/resources/definitions` is a test, with
/// Java and Kotlin sources (`src/`, `test/` for the test sources, and `lib/` for those of a library, which are not
/// measured) and the values worked out from the help of each metric, not from what the plugin gives (`expected.tsv`).
///
/// A line of that file is `metric id`, `element` and `value`, with a tab between them. The element has the name of its row
/// in an export, and the value is a number, a fraction such as `2/3`, or `-` for an element without a value. Every element
/// that has a value of a metric of the file has to be there, unless the metric has a line with the element `...`. A line
/// that starts with `#` is a comment: the reason of the values that need one.
public class MetricDefinitionsTest extends LightJavaCodeInsightFixtureTestCase {

    private static final Path CASES = Path.of("src/test/resources/definitions");
    private static final String OTHERS = "...";
    private static final String NO_VALUE = "-";

    private final Path directory;

    private MetricDefinitionsTest(Path directory) {
        this.directory = directory;
        setName(directory.getFileName().toString());
    }

    public static Test suite() throws IOException {
        final TestSuite suite = new TestSuite(MetricDefinitionsTest.class.getName());
        try (Stream<Path> cases = Files.list(CASES)) {
            cases.filter(Files::isDirectory).sorted().forEach(each -> suite.addTest(new MetricDefinitionsTest(each)));
        }
        return suite;
    }

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_25;
    }

    @Override
    protected void runTestRunnable(@NotNull ThrowableRunnable<Throwable> testRunnable) throws Throwable {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final Path junit = Path.of(PathManager.getJarPathForClass(org.junit.Test.class));
        VfsRootAccess.allowRootAccess(getTestRootDisposable(), junit.toString());
        PsiTestUtil.addLibrary(getTestRootDisposable(), getModule(), "junit", junit.getParent().toString(),
                junit.getFileName().toString());
        // the Lombok plugin generates members only in a project that has this library
        PsiTestUtil.addLibrary(getTestRootDisposable(), getModule(), "Maven: org.projectlombok:lombok:1.18.48", "");
        final VirtualFile tests = myFixture.getTempDirFixture().findOrCreateDir("tests");
        PsiTestUtil.addSourceRoot(getModule(), tests, true);
        try {
            addFiles(directory.resolve("lib"), "");
            final List<VirtualFile> measured = new ArrayList<>(addFiles(directory.resolve("src"), ""));
            measured.addAll(addFiles(directory.resolve("test"), "tests/"));
            check(Files.isDirectory(directory.resolve("lib")) ? new AnalysisScope(getProject(), measured)
                    : new AnalysisScope(getProject()));
        } finally {
            PsiTestUtil.removeSourceRoot(getModule(), tests);
        }
    }

    private List<VirtualFile> addFiles(Path root, String prefix) throws IOException {
        final List<VirtualFile> added = new ArrayList<>();
        if (!Files.isDirectory(root)) {
            return added;
        }
        try (Stream<Path> files = Files.walk(root)) {
            for (final Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                added.add(myFixture.addFileToProject(prefix + root.relativize(file).toString().replace('\\', '/'),
                        Files.readString(file).replace("\r\n", "\n")).getVirtualFile());
            }
        }
        return added;
    }

    private void check(AnalysisScope scope) throws IOException {
        final Map<String, Map<String, String>> expected = expected();
        final List<Metric> metrics = new ArrayList<>();
        for (final MetricProvider provider : MetricProvider.EXTENSION_POINT_NAME.getExtensionList()) {
            provider.getMetrics().stream().filter(metric -> expected.containsKey(metric.getId())).forEach(metrics::add);
        }
        assertEquals("metrics of " + directory, expected.size(), metrics.size());
        final MetricsRun run = BackgroundRun.calculate(getProject(), scope,
                BackgroundRun.enabledProfile("definitions", metrics), 120_000);
        assertEmpty(run.getFailedMetrics());
        assertEmpty(run.getPartialMetrics());
        final List<String> wrong = new ArrayList<>();
        for (final Metric metric : metrics) {
            final Map<String, String> values = new TreeMap<>(expected.get(metric.getId()));
            final boolean partial = values.remove(OTHERS) != null;
            final MetricsResult result = run.getResults(metric.getLevel());
            final Map<String, Double> actual = new TreeMap<>();
            for (final String element : result.getMeasuredObjects()) {
                final MetricsResult.Fraction fraction = result.getFractionForMetric(metric, element);
                if (fraction != null && fraction.denominator() != 0) {
                    actual.put(element, fraction.numerator() / fraction.denominator());
                }
            }
            values.forEach((element, value) -> {
                final Double found = actual.remove(element);
                if (value.equals(NO_VALUE) ? found != null : found == null || !same(number(value), found)) {
                    wrong.add(metric.getId() + "\t" + element + "\texpected " + value + "\tbut was " + found);
                }
            });
            if (!partial) {
                actual.forEach((element, found) ->
                        wrong.add(metric.getId() + "\t" + element + "\tnot expected\tbut was " + found));
            }
        }
        assertEquals("", String.join("\n", wrong));
        KeptCycles.check(getProject(), scope);
        KeptCouplings.check(getProject(), scope);
    }

    private Map<String, Map<String, String>> expected() throws IOException {
        final Map<String, Map<String, String>> expected = new LinkedHashMap<>();
        for (final String line : Files.readAllLines(directory.resolve("expected.tsv"))) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            final String[] cells = line.split("\t");
            final String value = cells.length > 2 ? cells[2].strip() : "";
            assertTrue(line, cells.length > 2 || cells[1].equals(OTHERS));
            assertNull("twice: " + line, expected.computeIfAbsent(cells[0], id -> new LinkedHashMap<>()).put(cells[1], value));
        }
        return expected;
    }

    private static double number(String value) {
        final String[] terms = value.split("/");
        return terms.length == 1 ? Double.parseDouble(value)
                : Double.parseDouble(terms[0]) / Double.parseDouble(terms[1]);
    }

    private static boolean same(double expected, double actual) {
        return Math.abs(expected - actual) <= 1e-6 * Math.max(1, Math.abs(expected));
    }
}
