package stau.metro.metrics;

import com.intellij.psi.PsiFile;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The line and file count metrics of a file type share one calculator and differ only in the constructor argument
 * that selects the files. The fixture has a distinct file count and line count per file type, so that swapping the
 * argument of any of them changes its value. Uses only the public Metric API.
 *
 * <p>Metrics whose createComputation passes more than {@code this}: LinesOfCode, NumFiles (all files),
 * LinesOf/Num... Java, Kotlin, XML, HTML, each at module and project level (20 in all).
 *
 * <p>The six Halstead measures of methods share HalsteadMethodCalculator and those of classes share
 * HalsteadClassCalculator; they differ in the measure function, so each must give its own value.
 */
public class ParameterizedCalculatorMetricsTest extends MetricTestCase {

    // File type -> files and non-blank lines in the fixture. The rest of the fixture is a .kts script (2 lines) and
    // a .txt file (1 line); the empty type is every file.
    private static final Map<String, Integer> FILES = Map.of("Java", 2, "Kotlin", 3, "XML", 4, "HTML", 5, "", 16);
    private static final Map<String, Integer> LINES = Map.of("Java", 7, "Kotlin", 11, "XML", 13, "HTML", 17, "", 51);

    private List<PsiFile> files() {
        final List<PsiFile> files = new ArrayList<>();
        // Java: 2 files, 3 + 4 lines
        files.add(myFixture.addFileToProject("J1.java", "class J1 {\n  int a;\n}\n"));
        files.add(myFixture.addFileToProject("J2.java", "class J2 {\n  int a;\n  int b;\n}\n"));
        // Kotlin: 3 files, 2 + 4 + 5 lines
        files.add(myFixture.addFileToProject("k/K1.kt", "package k\nfun a() = 1\n"));
        files.add(myFixture.addFileToProject("k/K2.kt", "package k\nfun a() = 1\nfun b() = 2\nfun c() = 3\n"));
        files.add(myFixture.addFileToProject("k/K3.kt",
                "package k\nfun a() = 1\nfun b() = 2\nfun c() = 3\nfun d() = 4\n"));
        // XML: 4 files, 1 + 2 + 4 + 6 lines
        files.add(myFixture.addFileToProject("x1.xml", "<a/>\n"));
        files.add(myFixture.addFileToProject("x2.xml", "<a>\n</a>\n"));
        files.add(myFixture.addFileToProject("x3.xml", "<a>\n<b/>\n<c/>\n</a>\n"));
        files.add(myFixture.addFileToProject("x4.xml", "<a>\n<b/>\n<c/>\n<d/>\n<e/>\n</a>\n"));
        // HTML: 5 files, 1 + 2 + 3 + 5 + 6 lines
        files.add(myFixture.addFileToProject("h1.html", "<p></p>\n"));
        files.add(myFixture.addFileToProject("h2.html", "<p>\n</p>\n"));
        files.add(myFixture.addFileToProject("h3.html", "<p>\n<i></i>\n</p>\n"));
        files.add(myFixture.addFileToProject("h4.html", "<p>\n<i></i>\n<i></i>\n<i></i>\n</p>\n"));
        files.add(myFixture.addFileToProject("h5.html", "<p>\n<i></i>\n<i></i>\n<i></i>\n<i></i>\n</p>\n"));
        // Neither counted by a type metric: a Kotlin script and a file of unknown type
        files.add(myFixture.addFileToProject("build.gradle.kts", "plugins {\n}\n"));
        files.add(myFixture.addFileToProject("notes.unknownext", "text\n"));
        return files;
    }

    public void testEachMetricCountsOnlyItsFileType() {
        final Map<String, Metric> byId = new HashMap<>();
        for (Metric metric : CatalogTestSupport.builtInMetrics()) {
            byId.put(metric.getId(), metric);
        }
        final List<PsiFile> files = files();
        int checked = 0;
        for (String type : List.of("Java", "Kotlin", "XML", "HTML", "")) {
            final int totalFiles = FILES.get(type);
            final int totalLines = LINES.get(type);
            final String name = type.toLowerCase();
            final String numName = type.isEmpty() ? "files" : name + "-files";
            final String linesName = type.isEmpty() ? "loc" : name + "-lines";
            for (String level : List.of("module", "project")) {
                final String key = level.equals("module") ? getModule().getName() : "project";
                assertValue(byId, level + "." + numName, key, files, totalFiles);
                assertValue(byId, level + "." + linesName, key, files, totalLines);
                checked += 2;
            }
        }
        assertEquals(20, checked);
    }

    private void assertValue(Map<String, Metric> byId, String id, String key, List<PsiFile> files, int expected) {
        final Metric metric = byId.get(id);
        assertNotNull("No metric " + id, metric);
        assertEquals(id, (double) expected, calculate(metric, files).get(key), 0.0);
    }

    private static final String HALSTEAD_SRC = """
            class A {
                int f;
                void m() { f = f + f + f; }
            }
            """;

    public void testEachHalsteadMeasureOfAMethodGivesItsOwnValue() {
        final List<PsiFile> files = addClasses(HALSTEAD_SRC);
        // N1 = 4, n1 = 3, N2 = 4, n2 = 1: length 8, vocabulary 4, volume 16, difficulty 6, effort 96
        final double effort = 96.0;
        assertEquals(8.0, calculate(MethodMetrics.HALSTEAD_LENGTH, files).get("A.m"), 1.0e-9);
        assertEquals(4.0, calculate(MethodMetrics.HALSTEAD_VOCABULARY, files).get("A.m"), 1.0e-9);
        assertEquals(16.0, calculate(MethodMetrics.HALSTEAD_VOLUME, files).get("A.m"), 1.0e-9);
        assertEquals(6.0, calculate(MethodMetrics.HALSTEAD_DIFFICULTY, files).get("A.m"), 1.0e-9);
        assertEquals(effort, calculate(MethodMetrics.HALSTEAD_EFFORT, files).get("A.m"), 1.0e-9);
        assertEquals(Math.pow(effort, 2.0 / 3.0) / 3000.0,
                calculate(MethodMetrics.HALSTEAD_BUGS, files).get("A.m"), 1.0e-9);
    }

    public void testEachHalsteadMeasureOfAClassGivesItsOwnValue() {
        final List<PsiFile> files = addClasses(HALSTEAD_SRC);
        // N1 = 6, n1 = 5, N2 = 4, n2 = 1: length 10, vocabulary 6, difficulty 10
        final double volume = 10.0 * Math.log(6.0) / Math.log(2.0);
        final double effort = 10.0 * volume;
        assertEquals(10.0, calculate(ClassMetrics.HALSTEAD_LENGTH, files).get("A"), 1.0e-9);
        assertEquals(6.0, calculate(ClassMetrics.HALSTEAD_VOCABULARY, files).get("A"), 1.0e-9);
        assertEquals(volume, calculate(ClassMetrics.HALSTEAD_VOLUME, files).get("A"), 1.0e-9);
        assertEquals(10.0, calculate(ClassMetrics.HALSTEAD_DIFFICULTY, files).get("A"), 1.0e-9);
        assertEquals(effort, calculate(ClassMetrics.HALSTEAD_EFFORT, files).get("A"), 1.0e-9);
        assertEquals(Math.pow(effort, 2.0 / 3.0) / 3000.0,
                calculate(ClassMetrics.HALSTEAD_BUGS, files).get("A"), 1.0e-9);
    }
}
