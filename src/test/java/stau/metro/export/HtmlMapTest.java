package stau.metro.export;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.regex.Pattern;

import static stau.metro.testutil.Languages.english;

public class HtmlMapTest extends BasePlatformTestCase {

    private static final Metric LINES = ClassMetrics.SOURCE_LINES_OF_CODE;
    private static final Metric COMPLEXITY = MethodMetrics.CYCLOMATIC_COMPLEXITY;

    private static MetricsRun emptyRun() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("Mine");
        run.setTimestamp(new TimeStamp());
        return run;
    }

    // The lines of a class have no thresholds, and the complexity of a method warns above 10 and fails above 20
    private static MetricsProfile profile() {
        final MetricInstance complexity = new MetricInstance(COMPLEXITY);
        complexity.setEnabled(true);
        complexity.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(10));
        complexity.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(20));
        return new MetricsProfile("Mine", List.of(complexity));
    }

    private static HtmlMap map(final MetricsRun run, final ExportContent content) {
        return HtmlMap.of(new HtmlReport(run, profile(), content, Acceptances.NONE, ChangeFrequency.NONE));
    }

    private static String html(final MetricsRun run, final ExportContent content) {
        return english(() -> {
            final StringWriter out = new StringWriter();
            try (PrintWriter writer = new PrintWriter(out)) {
                map(run, content).write(writer);
            }
            return out.toString();
        });
    }

    private static String html(final MetricsRun run) {
        return html(run, ExportContent.ALL);
    }

    private static MetricsRun twoClasses() {
        final MetricsRun run = emptyRun();
        run.getResults(MetricLevel.CLASS).postValue(LINES, "p.Big", 300.0);
        run.getResults(MetricLevel.CLASS).postValue(LINES, "p.Small", 100.0);
        return run;
    }

    public void testWithoutTheLinesOfTwoClassesThereIsNoMap() {
        final MetricsRun none = emptyRun();
        none.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.A.m()", 1.0);
        assertNull(map(none, ExportContent.ALL));

        final MetricsRun one = emptyRun();
        one.getResults(MetricLevel.CLASS).postValue(LINES, "p.A", 10.0);
        one.getResults(MetricLevel.CLASS).postValue(LINES, "p.Empty", 0.0);
        assertNull(map(one, ExportContent.ALL));
    }

    public void testLinesThatMayBePartialDrawNoMap() {
        final MetricsRun run = twoClasses();
        run.getResults(MetricLevel.INTERFACE).postValue(InterfaceMetrics.SOURCE_LINES_OF_CODE, "p.I", 5.0);
        run.setPartialMetrics(List.of(LINES));
        assertNull(map(run, ExportContent.ALL));

        // the interfaces are half of the map
        run.setPartialMetrics(List.of(InterfaceMetrics.SOURCE_LINES_OF_CODE));
        assertNull(map(run, ExportContent.ALL));

        run.setPartialMetrics(List.of(COMPLEXITY));
        assertNotNull(map(run, ExportContent.ALL));
    }

    public void testWithoutTheSourceLinesTheMapHasTheLines() {
        final MetricsRun run = emptyRun();
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.LINES_OF_CODE, "p.A", 10.0);
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.LINES_OF_CODE, "p.B", 20.0);

        assertTrue(html(run).contains("Size: " + english(ClassMetrics.LINES_OF_CODE::getDisplayName) + "."));
    }

    public void testTheAreaOfAClassIsThatOfItsLines() {
        final String html = html(twoClasses());

        final double big = areaOf(html, "class-1");
        final double small = areaOf(html, "class-2");
        assertEquals(html, 3.0, big / small, 0.02);
    }

    private static double areaOf(final String html, final String row) {
        final var rect = Pattern.compile("<a href=\"#" + row + "\"[^>]*><rect [^>]*width=\"([\\d.]+)\" height=\"([\\d.]+)\"")
                .matcher(html);
        assertTrue(html, rect.find());
        return Double.parseDouble(rect.group(1)) * Double.parseDouble(rect.group(2));
    }

    public void testAClassHasTheWorstSeverityOfItsMethodsAndTellsIt() {
        final MetricsRun run = twoClasses();
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.Small.slow()", 12.0);
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.Small.broken()", 31.0);

        final String html = html(run);

        assertTrue(html, html.contains("<a href=\"#class-2\" tabindex=\"-1\" class=\"error\"><rect fill=\"#d03a3c\""));
        assertTrue(html, html.contains("<title>p.Small\n100 lines\nError\nbroken(): Cyclomatic Complexity 31 (error above"
                + " 20)\nmethods beyond thresholds: 2 · errors: 1</title><text"));
        assertTrue(html, html.contains(">✖ Small</text></a>"));
        // the other one has a color of its own and no symbol
        assertTrue(html, html.contains("<title>p.Big\n300 lines</title><text"));
        assertTrue(html, html.contains(">Big</text></a>"));
        assertTrue(html, html.contains("aria-label=\"Map of the classes and interfaces by size."
                + " Elements: 2, errors: 1, warnings: 0."));
    }

    public void testANestedClassIsInThePackageOfItsOwner() {
        final MetricsRun run = twoClasses();
        run.getResults(MetricLevel.CLASS).postValue(LINES, "p.Big.Inner", 50.0);
        run.getResults(MetricLevel.INTERFACE).postValue(InterfaceMetrics.SOURCE_LINES_OF_CODE, "q.Port", 20.0);
        // the annotation that owns it has no row, but the run has its package
        run.getResults(MetricLevel.CLASS).postValue(LINES, "q.Marker.Default", 30.0);
        run.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.LINES_OF_CODE, "p", 1.0);
        run.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.LINES_OF_CODE, "q", 1.0);

        final String html = html(run);

        final List<String> packages = Pattern.compile("<g class=\"package\"><rect [^>]*><title>([^<]*)</title>")
                .matcher(html).results().map(match -> match.group(1)).toList();
        assertEquals(List.of("p\n450 lines", "q\n50 lines"), packages);
    }

    public void testAClassWithoutPackageIsInTheDefaultOne() {
        final MetricsRun run = twoClasses();
        run.getResults(MetricLevel.CLASS).postValue(LINES, "Main", 50.0);

        assertTrue(html(run).contains("<title>(default package)\n50 lines</title>"));
    }

    // Thousands of rectangles that nobody can see would be most of the file; their lines are still in the map
    public void testTheSmallestClassesOfAHugeProjectAreOneRectangleOfTheirPackage() {
        final MetricsRun run = emptyRun();
        for (int i = 0; i < HtmlMap.MAX_DRAWN + 500; i++) {
            run.getResults(MetricLevel.CLASS).postValue(LINES, "p.C" + i, i < 500 ? 1.0 : 10.0);
        }
        // the smallest one is drawn on its own, as it is a hot spot
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.C0.broken()", 31.0);

        final String html = html(run);

        assertEquals(HtmlMap.MAX_DRAWN, Pattern.compile("<a href=").matcher(html).results().count());
        assertTrue(html, html.contains("class=\"error\""));
        assertTrue(html, html.contains("<title>Smaller ones, drawn together: 500\n509 lines</title>"));
        assertTrue(html, html.contains("<title>p\n20,500 lines</title>"));
    }

    public void testWithoutTablesTheRectanglesAreNoLinks() {
        final String html = html(twoClasses(), ExportContent.SUMMARY);

        assertFalse(html, html.contains("<a "));
        assertFalse(html, html.contains("Choose one"));
        assertTrue(html, html.contains("<title>p.Big\n300 lines</title>"));
    }

    public void testANameIsEscapedAndIsNotCutInsideACharacter() {
        final MetricsRun run = emptyRun();
        final String hostile = "p.</text><script>alert('x')</script>&\"";
        run.getResults(MetricLevel.CLASS).postValue(LINES, hostile, 10.0);
        run.getResults(MetricLevel.CLASS).postValue(LINES, "p." + "\uD83D\uDE80".repeat(300), 10.0);
        run.getResults(MetricLevel.CLASS).postValue(LINES, "p.x" + "\uD83D\uDE80".repeat(300), 10.0);

        final String html = html(run);

        assertFalse(html, html.contains("<script"));
        assertTrue(html, html.contains("<title>" + HtmlExporter.escape(hostile) + "\n10 lines</title>"));
        assertTrue(html, html.contains("…</text>"));
        for (int i = 0; i < html.length(); i++) {
            if (Character.isHighSurrogate(html.charAt(i))) {
                assertTrue(Character.isLowSurrogate(html.charAt(++i)));
            } else {
                assertFalse(Character.isLowSurrogate(html.charAt(i)));
            }
        }
    }
}
