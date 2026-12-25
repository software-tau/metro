package stau.metro.export;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.i18n.MetroBundle;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.PluginVersion;
import stau.metro.run.TimeStamp;
import stau.metro.testutil.TestMetric;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

public class HtmlExporterTest extends BasePlatformTestCase {

    private static final Metric COMPLEXITY = new TestMetric("Cx", "Complexity of the method", "CX", MetricLevel.METHOD);
    private static final Metric SIZE = new TestMetric("Sz", "Size of the class", "SZ", MetricLevel.CLASS);
    private static final Metric COMPLEXITYOFCLASS = new TestMetric("Cc", "Complexity of the class", "CC",
            MetricLevel.CLASS);
    private static final String PAYLOAD = "<script>alert(\"x\")</script>";

    // CX warns above 10 and fails above 20; SZ has no thresholds
    private static MetricsProfile profile() {
        final MetricInstance complexity = new MetricInstance(COMPLEXITY);
        complexity.setEnabled(true);
        complexity.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(10));
        complexity.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(20));
        final MetricInstance size = new MetricInstance(SIZE);
        size.setEnabled(true);
        return new MetricsProfile("Mine", List.of(complexity, size));
    }

    private static MetricsRun sampleRun() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("Mine");
        run.setProjectName("shop");
        run.setScopeName("Whole project");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.CLASS).postValue(SIZE, "p.Big", 1234.0);
        run.getResults(MetricLevel.CLASS).postValue(SIZE, "p.Small", 5.0);
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.Big.fine()", 3.0);
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.Big.slow()", 12.0);
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.Big.broken()", 31.0);
        return run;
    }

    private static String html(MetricsRun run, MetricsProfile profile) {
        try {
            final StringWriter out = new StringWriter();
            try (PrintWriter writer = new PrintWriter(out)) {
                new HtmlExporter(run, profile).export(writer);
            }
            return out.toString();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static String englishHtml(MetricsRun run) {
        return english(() -> html(run, profile()));
    }

    public void testEscapeCoversTheCharactersOfMarkupAndOfAttributes() {
        assertEquals("a&amp;b&lt;c&gt;d&quot;e&#39;f", HtmlExporter.escape("a&b<c>d\"e'f"));
        assertEquals("�", HtmlExporter.escape("\u0000"));
        assertEquals("a\nb\tc", HtmlExporter.escape("a\nb\tc"));
        assertEquals("", HtmlExporter.escape(null));
    }

    public void testTheDocumentHasTheStructureOfAReport() {
        final String html = englishHtml(sampleRun());

        assertTrue(html, html.startsWith("<!DOCTYPE html>\n<html lang=\"en\">"));
        assertTrue(html, html.contains("<meta charset=\"utf-8\">"));
        assertTrue(html, html.contains("<meta name=\"color-scheme\" content=\"light dark\">"));
        assertTrue(html, html.contains("<title>Stau Metro report - shop</title>"));
        assertTrue(html, html.contains("<h1>Stau Metro report</h1>"));
        assertTrue(html, html.contains("<dt>Project</dt><dd>shop</dd>"));
        assertTrue(html, html.contains("<dt>Scope</dt><dd>Whole project</dd>"));
        assertTrue(html, html.contains("<dt>Profile</dt><dd>Mine</dd>"));
        assertTrue(html, html.contains("<dt>Plugin version</dt><dd>" + HtmlExporter.escape(PluginVersion.get())
                + "</dd>"));
        assertTrue(html, html.contains("<dt>Run at</dt><dd>"));
        assertTrue(html, html.contains("<h2 id=\"summary\">Summary</h2>"));
        assertTrue(html, html.contains("<h2 id=\"level-method\">Method metrics</h2>"));
        assertTrue(html, html.contains("<h2 id=\"level-class\">Class metrics</h2>"));
        assertFalse(html, html.contains("level-package"));
        assertTrue(html, html.contains("<a href=\"#level-class\">Class metrics</a>"));
        assertTrue(html, html.contains("<th scope=\"col\" class=\"num\" title=\"Complexity of the method\">CX</th>"));
        assertTrue(html, html.contains("<th scope=\"row\">p.Big.slow()</th>"));
        assertTrue(html, html.trim().endsWith("</html>"));
        assertEquals(count(html, "<table>"), count(html, "</table>"));
        assertEquals(count(html, "<tr>"), count(html, "</tr>"));
    }

    public void testTheDocumentLoadsNothingFromTheNetwork() {
        final String html = englishHtml(sampleRun());

        assertTrue(html, html.contains("http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; "
                + "style-src 'unsafe-inline'\""));
        assertFalse(html, html.contains("<script"));
        assertFalse(html, html.contains("<link"));
        assertFalse(html, html.contains("<img"));
        assertFalse(html, html.contains("<iframe"));
        assertFalse(html, html.contains("@import"));
        assertFalse(html, html.contains("url("));
        assertFalse(html, html.contains("src="));
        assertFalse(html, html.contains("http:"));
        assertFalse(html, html.contains("https:"));
        // the only links are the anchors of the sections
        final var links = Pattern.compile("href=\"([^\"]*)\"").matcher(html);
        while (links.find()) {
            assertTrue(links.group(1), links.group(1).startsWith("#"));
        }
        assertEquals(1, count(html, "<style>"));
    }

    public void testTheReportFollowsTheDarkModeOfTheSystem() {
        final String html = englishHtml(sampleRun());

        assertTrue(html, html.contains("@media (prefers-color-scheme: dark)"));
        assertTrue(html, html.contains("color-scheme: light dark"));
    }

    public void testEveryTextFromTheCodeOrTheSnapshotIsEscaped() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("profile " + PAYLOAD);
        run.setProjectName("project " + PAYLOAD);
        run.setScopeName("scope \"" + PAYLOAD);
        run.setTimestamp(new TimeStamp());
        final Metric strange = new TestMetric("Strange", "Size & \"weight\" " + PAYLOAD, "S<W>", MetricLevel.METHOD);
        run.getResults(MetricLevel.METHOD).postValue(strange, "p.K." + PAYLOAD + "()", 50.0);
        run.getResults(MetricLevel.CLASS).postValue(SIZE, "p.K<" + PAYLOAD + ">", 1.0);
        final MetricInstance instance = new MetricInstance(strange);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(10));
        instance.setEnabled(true);

        final String html = english(() -> html(run, new MetricsProfile("x", List.of(instance))));

        assertFalse(html, html.contains("<script"));
        assertFalse(html, html.contains("</script"));
        assertFalse(html, html.contains("alert(\"x\")"));
        final String escaped = "&lt;script&gt;alert(&quot;x&quot;)&lt;/script&gt;";
        assertTrue(html, html.contains("<dd>project " + escaped + "</dd>"));
        assertTrue(html, html.contains("<dd>scope &quot;" + escaped + "</dd>"));
        assertTrue(html, html.contains("<dd>profile " + escaped + "</dd>"));
        assertTrue(html, html.contains("<title>Stau Metro report - project " + escaped + "</title>"));
        assertTrue(html, html.contains("title=\"Size &amp; &quot;weight&quot; " + escaped + "\">S&lt;W&gt;</th>"));
        assertTrue(html, html.contains("<th scope=\"row\">p.K." + escaped + "()</th>"));
        assertTrue(html, html.contains("<th scope=\"row\">p.K&lt;" + escaped + "&gt;</th>"));
        // the explanation of the hot spot has the abbreviation of the metric
        assertTrue(html, html.contains("S&lt;W&gt; 50 &gt; error 10"));
    }

    public void testACellBeyondAThresholdHasAMarkerAndATextBesidesItsColour() {
        final String html = englishHtml(sampleRun());

        final String warning = "<td class=\"num warning\" title=\"CX 12 &gt; warning 10\">"
                + "<span class=\"mark\" aria-hidden=\"true\">▲</span><span class=\"sr\">Warning: </span>12</td>";
        final String error = "<td class=\"num error\" title=\"CX 31 &gt; error 20\">"
                + "<span class=\"mark\" aria-hidden=\"true\">✖</span><span class=\"sr\">Error: </span>31</td>";
        assertTrue(html, html.contains(warning));
        assertTrue(html, html.contains(error));
        // a value within its thresholds, and a metric without thresholds, have neither
        assertTrue(html, html.contains("<td class=\"num\">3</td>"));
        assertTrue(html, html.contains("<td class=\"num\">1,234</td>"));
        assertEquals(1, count(html, "class=\"num warning\""));
        assertEquals(1, count(html, "class=\"num error\""));
    }

    public void testTheLegendNamesTheMarkers() {
        final String html = englishHtml(sampleRun());

        assertTrue(html, html.contains("Cells beyond a threshold are marked: <span class=\"mark\" "
                + "aria-hidden=\"true\">▲</span>Warning, <span class=\"mark\" aria-hidden=\"true\">✖</span>"
                + "Error"));
    }

    public void testTheSummaryListsTheHotSpotsWorstFirstWithTheMethodsUnderTheirClass() {
        final String html = englishHtml(sampleRun());

        assertTrue(html, html.contains("Hot spots: 2 of 5 elements · errors: 1"));
        final int error = html.indexOf("<th scope=\"row\" class=\"child\">broken()</th>");
        final int warning = html.indexOf("<th scope=\"row\" class=\"child\">slow()</th>");
        assertTrue(html, error > 0 && warning > error);
        // the class is a row of its own, listed only for its methods, before them
        final int owner = html.indexOf("<th scope=\"row\">p.Big</th><td>class</td>");
        assertTrue(html, owner > 0 && owner < error);
        assertTrue(html, html.contains("<td class=\"error\"><span class=\"mark\" aria-hidden=\"true\">✖</span>"
                + "Error</td><th scope=\"row\" class=\"child\">broken()</th><td>method</td><td class=\"num\">+55%</td>"
                + "<td class=\"num\">1</td><td>CX 31 &gt; error 20</td>"));
        assertTrue(html, html.contains("<td>methods beyond thresholds: 2 · errors: 1</td>"));
    }

    // MTR-195: the rules of the smells found above the table, and the values in the title of the cell
    public void testTheSummaryNamesTheDesignSmellsWhenThereAreSome() {
        final MetricsRun run = sampleRun();
        SmellyRun.postFeatureEnvyAndBrainMethod(run, "p.Big.broken()");
        final String html = englishHtml(run);

        assertTrue(html, html.contains("<ul>\n<li>Feature Envy: ATFD &gt; 5, LAA &lt; 33.00%, FDP ≤ 5</li>\n"
                + "<li>Brain Method: LOC &gt; 65, v(G) ≥ 4, NBD ≥ 3, NOAV &gt; 7</li>\n</ul>\n"));
        assertTrue(html, html.contains("<th scope=\"col\">Category</th><th scope=\"col\">Smells</th>"));
        assertTrue(html, html.contains("broken()</th><td>method</td><td title=\"Feature Envy: ATFD 6 &gt; 5, LAA 10.00%"
                + " &lt; 33.00%, FDP 2 ≤ 5\nBrain Method: LOC 90 &gt; 65, v(G) 12 ≥ 4, NBD 4 ≥ 3, NOAV 11 &gt; 7\">"
                + "Feature Envy, Brain Method</td>"));
        assertTrue(html, html.contains("<th scope=\"row\">p.Big</th><td>class</td><td title=\"In its methods: Feature"
                + " Envy 1, Brain Method 1\">in methods: 2</td>"));
        assertTrue(html, html.contains("slow()</th><td>method</td><td></td>"));
        assertFalse(englishHtml(sampleRun()).contains("Smells"));
    }

    // MTR-194: slow() was not counted, and the class is listed only for its methods
    public void testTheSummaryHasTheCommitsAndThePriorityWhenTheyWereCounted() {
        final ChangeFrequency frequency = new ChangeFrequency(LocalDate.of(2025, 12, 22),
                Map.of(MetricLevel.METHOD, Map.of("p.Big.broken()", 20)), List.of());
        final String html = english(() -> {
            final StringWriter out = new StringWriter();
            try (PrintWriter writer = new PrintWriter(out)) {
                new HtmlExporter(sampleRun(), profile(), ExportContent.ALL, Acceptances.NONE, frequency)
                        .export(writer);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
            return out.toString();
        });

        assertTrue(html, html.contains("<p>Commits: those since December 22, 2025 that changed the file of the"
                + " element, in any part of it. Priority: the excess multiplied by the commits.</p>"));
        assertTrue(html, html.contains("<th scope=\"col\" class=\"num\">Excess</th><th scope=\"col\" class=\"num\">"
                + "Commits</th><th scope=\"col\" class=\"num\">Priority</th>"));
        assertTrue(html, html.contains("broken()</th><td>method</td><td class=\"num\">+55%</td><td class=\"num\">20</td>"
                + "<td class=\"num\">11</td><td class=\"num\">1</td>"));
        assertTrue(html, html.contains("slow()</th><td>method</td><td class=\"num\">+20%</td><td class=\"num\"></td>"
                + "<td class=\"num\"></td><td class=\"num\">1</td>"));
        assertFalse(englishHtml(sampleRun()).contains("Priority"));
    }

    public void testTheSummaryExplainsWhyItHasNoHotSpots() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("Mine");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.A.m()", 3.0);

        final String html = english(() -> html(run, profile()));

        assertTrue(html, html.contains("<p>No value is beyond a threshold · elements: 1</p>"));
        assertFalse(html, html.contains("class=\"num warning\""));
        assertFalse(html, html.contains("<dt>Project</dt>"));
        assertFalse(html, html.contains("<dt>Scope</dt>"));
    }

    public void testAMetricOutsideTheProfileHasNoThresholds() {
        final String html = english(() -> html(sampleRun(), new MetricsProfile("Other", List.of())));

        assertFalse(html, html.contains("class=\"num warning\""));
        assertFalse(html, html.contains("class=\"num error\""));
        assertTrue(html, html.contains("<p>The metrics of this profile have no thresholds, so there are no hot spots</p>"));
        assertTrue(html, html.contains("<td class=\"num\">31</td>"));
    }

    public void testAMissingValueIsNamedForAScreenReader() {
        final MetricsRun run = sampleRun();
        run.getResults(MetricLevel.CLASS).postValue(COMPLEXITYOFCLASS, "p.Big", 2.0);

        final String html = english(() -> html(run, profile()));

        assertTrue(html, html.contains("<td class=\"num empty\"><span aria-hidden=\"true\">–</span>"
                + "<span class=\"sr\">No value</span></td>"));
    }

    public void testTheTablesHaveTheTotalAndTheAverageOfTheirMetrics() {
        final String html = englishHtml(sampleRun());

        assertTrue(html, html.contains("<tfoot>"));
        assertTrue(html, html.contains("<tr><th scope=\"row\">Total</th><td class=\"num\">1,239</td></tr>"));
        assertTrue(html, html.contains("<tr><th scope=\"row\">Average</th><td class=\"num\">619.50</td></tr>"));
    }

    // Its rows count the same code once for each package it is in: they are not added up
    public void testARecursiveMetricHasNoTotalNorAverage() {
        final MetricsRun run = sampleRun();
        final MetricsResult packages = run.getResults(MetricLevel.PACKAGE);
        packages.postValue(PackageMetrics.LINES_OF_CODE, "com.acme.app", 60.0);
        packages.postValue(PackageMetrics.LINES_OF_CODE, "com.acme.lib", 41.0);
        packages.postValue(PackageMetrics.LINES_OF_CODE_RECURSIVE, "com.acme", 101.0);
        packages.postValue(PackageMetrics.LINES_OF_CODE_RECURSIVE, "com.acme.app", 60.0);
        packages.postValue(PackageMetrics.LINES_OF_CODE_RECURSIVE, "com.acme.lib", 41.0);

        final String html = englishHtml(run);

        assertTrue(html, html.contains(
                "<tr><th scope=\"row\">Total</th><td class=\"num\">101</td><td class=\"num\"></td></tr>"));
        assertTrue(html, html.contains(
                "<tr><th scope=\"row\">Average</th><td class=\"num\">50.50</td><td class=\"num\"></td></tr>"));
    }

    public void testTheReportIsInTheLanguageOfThePlugin() {
        final String html = spanish(() -> html(sampleRun(), profile()));

        assertTrue(html, html.startsWith("<!DOCTYPE html>\n<html lang=\"es\">"));
        assertTrue(html, html.contains("<h1>Informe de Stau Metro</h1>"));
        assertTrue(html, html.contains("<dt>Proyecto</dt><dd>shop</dd>"));
        assertTrue(html, html.contains("<dt>Ámbito</dt>"));
        assertTrue(html, html.contains("<dt>Perfil</dt>"));
        assertTrue(html, html.contains("<dt>Versión del plugin</dt>"));
        assertTrue(html, html.contains("<h2 id=\"summary\">" + spanish(() -> MetroBundle.message("summary.tab"))
                + "</h2>"));
        assertTrue(html, html.contains("Métricas de método"));
        assertTrue(html, html.contains("<span class=\"sr\">Aviso: </span>12</td>"));
        assertTrue(html, html.contains("<span class=\"sr\">Error: </span>31</td>"));
        // the values follow the locale of the plugin
        assertTrue(html, html.contains("<td class=\"num\">1.234</td>"));
        assertFalse(html, html.contains("Plugin version"));
    }

    public void testTheTextsOfTheReportAreInBothBundles() {
        for (String key : List.of("html.title", "html.header.project", "html.header.scope", "html.header.profile",
                "html.header.date", "html.header.version", "html.legend", "html.nav", "html.column.severity",
                "html.no.value")) {
            assertFalse(key, english(() -> MetroBundle.message(key)).equals(spanish(() -> MetroBundle.message(key))));
        }
    }

    public void testTheFileIsWrittenInUtf8() throws IOException {
        final MetricsRun run = sampleRun();
        run.setProjectName("tienda ñ – 日本");
        final Path target = Files.createTempFile("report", ".html");
        try {
            new HtmlExporter(run, profile()).export(target.toString());
            final String text = Files.readString(target, StandardCharsets.UTF_8);
            assertTrue(text, text.contains("<dd>tienda ñ – 日本</dd>"));
        } finally {
            Files.delete(target);
        }
    }

    public void testAFailedExportKeepsThePreviousFile() throws IOException {
        final MetricsRun broken = sampleRun();
        broken.setProfileName(null);
        final Path target = Files.createTempFile("report", ".html");
        Files.writeString(target, "previous");
        try {
            new HtmlExporter(broken, profile()).export(target.toString());
            fail("Expected the export to fail");
        } catch (RuntimeException expected) {
            // the failure itself
        } finally {
            assertEquals("previous", Files.readString(target));
            Files.delete(target);
        }
    }

    public void testExportReportsAnIncompleteWrite() {
        final PrintWriter failing = new PrintWriter(new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("disk full");
            }
        });
        try {
            new HtmlExporter(sampleRun(), profile()).export(failing);
            fail("Expected an IOException");
        } catch (IOException e) {
            assertEquals(MetroBundle.message("export.incomplete"), e.getMessage());
        }
    }

    private static int count(String text, String part) {
        int count = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + part.length())) {
            count++;
        }
        return count;
    }
}
