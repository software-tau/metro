package stau.metro.export;

import com.intellij.psi.PsiFile;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.Metric;
import stau.metro.testutil.TestMetric;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

public class ExportersTest extends BasePlatformTestCase {

    private static final Metric STRANGE_METRIC =
            new TestMetric("Strange", "Size & \"weight\"", "S<W>", MetricLevel.CLASS);

    private static MetricsRun run(String profileName) {
        final MetricsRun run = new MetricsRun();
        run.setProfileName(profileName);
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.CLASS).postValue(STRANGE_METRIC, "a.B", 1.0);
        return run;
    }

    private static String export(Exporter exporter) throws IOException {
        final StringWriter out = new StringWriter();
        try (PrintWriter writer = new PrintWriter(out)) {
            exporter.export(writer);
        }
        return out.toString();
    }

    public void testExportToANameWithoutDirectoryUsesTheCurrentDirectory() throws IOException {
        final String name = "exporter-test-" + System.nanoTime() + ".csv";
        try {
            Exporter.exportToFile(out -> out.print("a,b"), name);
            assertEquals("a,b", Files.readString(Path.of(name).toAbsolutePath()));
        } finally {
            Files.deleteIfExists(Path.of(name).toAbsolutePath());
        }
    }

    public void testCsvEscapesCarriageReturn() {
        assertEquals("\"a\rb\"", CSVExporter.escape("a\rb"));
    }

    public void testCsvNeutralisesFormulas() {
        assertEquals("'=1+1", CSVExporter.escape("=1+1"));
        assertEquals("'+a", CSVExporter.escape("+a"));
        assertEquals("'-a", CSVExporter.escape("-a"));
        assertEquals("'@SUM(A1)", CSVExporter.escape("@SUM(A1)"));
        assertEquals("'\ta", CSVExporter.escape("\ta"));
        assertEquals("\"'\ra\"", CSVExporter.escape("\ra"));
        assertEquals("\"'=a,b\"", CSVExporter.escape("=a,b"));
        assertEquals("a=b", CSVExporter.escape("a=b"));
    }

    public void testCsvNeutralisesAFormulaInTheProfileNameButNotNegativeValues() throws IOException {
        final MetricsRun run = run("=1+1");
        run.getResults(MetricLevel.CLASS).postValue(STRANGE_METRIC, "a.C", -2.0);

        final String csv = export(new CSVExporter(run));

        assertTrue(csv, csv.startsWith("'=1+1,"));
        assertTrue(csv, csv.contains("a.C,-2"));
    }

    public void testCsvEscapesProfileNameAndHeaders() throws IOException {
        final String csv = export(new CSVExporter(run("mine, really")));
        assertTrue(csv, csv.startsWith("\"mine, really\","));
        assertTrue(csv, csv.contains("Class,S<W>"));
    }

    public void testXmlEscapesMetricNames() throws IOException {
        final String xml = export(new XMLExporter(run("p")));
        assertTrue(xml, xml.contains("name=\"Size &amp; &quot;weight&quot;\""));
        assertTrue(xml, xml.contains("abbreviation=\"S&lt;W&gt;\""));
    }

    public void testXmlWritesTheCategoryOfAClassMetric() throws IOException {
        final String xml = export(new XMLExporter(run("p")));
        assertTrue(xml, xml.contains("category=\"Class\""));
    }

    private static String exportUnchecked(Exporter exporter) {
        try {
            return export(exporter);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void testCsvDoesNotDependOnPluginLanguage() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD)
                .postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "a.B.m()", 3.0);
        final String english = StauLocale.withOverride(Locale.ENGLISH, () -> exportUnchecked(new CSVExporter(run)));
        final String spanish = StauLocale.withOverride(StauLocale.SPANISH, () -> exportUnchecked(new CSVExporter(run)));
        assertEquals(english, spanish);
    }

    public void testXmlDiffersByLanguageOnlyInTheMetricNames() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setProjectName("proj");
        run.setScopeName("whole project");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD)
                .postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "a.B.m()", 3.0);
        run.getResults(MetricLevel.CLASS)
                .postValue(ClassMetrics.AVERAGE_OPERATION_PARAMETERS, "a.B", 2.5);
        final String english = StauLocale.withOverride(Locale.ENGLISH, () -> exportUnchecked(new XMLExporter(run)));
        final String spanish = StauLocale.withOverride(StauLocale.SPANISH, () -> exportUnchecked(new XMLExporter(run)));

        // The names are the presentation part: they do change with the language
        assertFalse(english, english.equals(spanish));
        assertEquals(withoutNames(english), withoutNames(spanish));
        assertTrue(english, english.contains(" id=\"" + MethodMetrics.CYCLOMATIC_COMPLEXITY.getId() + "\""));
        assertTrue(spanish, spanish.contains(" id=\"" + ClassMetrics.AVERAGE_OPERATION_PARAMETERS.getId() + "\""));
    }

    private static String withoutNames(String xml) {
        return xml.replaceAll(" name=\"[^\"]*\"", "");
    }

    public void testXmlStartsWithTheDeclarationAndTheRootDescribesTheRun() throws IOException {
        final MetricsRun run = run("p");
        run.setProjectName("proj");
        run.setScopeName("whole project");

        final String xml = export(new XMLExporter(run));

        assertTrue(xml, xml.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + System.lineSeparator()
                + "<METRICS "));
        final String root = xml.substring(xml.indexOf("<METRICS "), xml.indexOf('>', xml.indexOf("<METRICS ")));
        assertTrue(root, root.contains(" profile=\"p\""));
        assertTrue(root, root.contains(" project=\"proj\""));
        assertTrue(root, root.contains(" scope=\"whole project\""));
        assertTrue(root, root.matches(".* version=\"[^\"]+\".*"));
    }

    // A Kotlin method row is filed under a key written as in Kotlin, with brackets, commas and arrows
    public void testAKotlinKeyIsOneCsvFieldAndEscapedInXml() throws IOException {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        final String key = "p.KKt.m(Map<String, Int>, (Int) -> Unit)";
        final PsiFile file = myFixture.addFileToProject("p/K.kt", "package p\nfun m(a: Map<String, Int>, f: (Int) -> Unit) {}\n");
        run.record(MethodMetrics.LINES_OF_CODE, key, file, 1.0, 1.0);

        final String csv = export(new CSVExporter(run));
        assertTrue(csv, csv.contains("\"p.KKt.m(Map<String, Int>, (Int) -> Unit)\",1" + System.lineSeparator()));

        final String xml = export(new XMLExporter(run));
        assertTrue(xml, xml.contains("measured=\"p.KKt.m(Map&lt;String, Int&gt;, (Int) -&gt; Unit)\""));
    }

    public void testCsvHeaderEscapesTheTimestamp() throws IOException {
        final MetricsRun run = run("mine, really");

        final String csv = export(new CSVExporter(run));

        // The timestamp contains a comma: the first line still has two fields
        final String firstLine = csv.substring(0, csv.indexOf(System.lineSeparator()));
        assertEquals("\"mine, really\",\"" + run.getTimestamp() + "\"", firstLine);
    }

    public void testCsvValuesDoNotDependOnTheJvmLocale() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        methods.postValue(MethodMetrics.LINES_OF_CODE, "a.B.m()", 1234.0);
        methods.postValue(MethodMetrics.HALSTEAD_BUGS, "a.B.m()", 0.0005);
        final MetricsResult classes = run.getResults(MetricLevel.CLASS);
        classes.postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "a.B", 3.0, 5.0);
        classes.postValue(ClassMetrics.AVERAGE_OPERATION_PARAMETERS, "a.B", 2.5);
        final Locale original = Locale.getDefault();
        final String csv;
        try {
            Locale.setDefault(Locale.of("es", "ES"));
            csv = exportUnchecked(new CSVExporter(run));
        } finally {
            Locale.setDefault(original);
        }

        // Raw values: no grouping, '.' as decimal separator, ratios as fractions, no scientific notation
        assertTrue(csv, csv.contains(",1234"));
        assertTrue(csv, csv.contains(",0.0005"));
        assertTrue(csv, csv.contains(",0.6"));
        assertTrue(csv, csv.contains(",2.5"));
        assertFalse(csv, csv.contains("E-"));
    }

    // The guard covers values published directly as non-finite doubles; BigDecimal cannot hold them
    public void testCsvWritesNonFiniteValues() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        final MetricsResult classes = run.getResults(MetricLevel.CLASS);
        classes.postValue(ClassMetrics.AVERAGE_OPERATION_PARAMETERS, "a.B", Double.POSITIVE_INFINITY);
        classes.postValue(ClassMetrics.AVERAGE_OPERATION_PARAMETERS, "a.C", Double.NaN);
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "a.B.m()", Double.NEGATIVE_INFINITY);

        final String csv = exportUnchecked(new CSVExporter(run));

        assertTrue(csv, csv.contains("a.B,Infinity"));
        assertTrue(csv, csv.contains("a.C,NaN"));
        assertTrue(csv, csv.contains("a.B.m(),-Infinity"));
    }

    private static PrintWriter failingWriter() {
        return new PrintWriter(new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("disk full");
            }
        });
    }

    public void testCsvExportReportsAnIncompleteWrite() {
        try {
            new CSVExporter(run("p")).export(failingWriter());
            fail("Expected an IOException");
        } catch (IOException e) {
            assertEquals(MetroBundle.message("export.incomplete"), e.getMessage());
        }
    }

    public void testXmlExportReportsAnIncompleteWrite() {
        try {
            new XMLExporter(run("p")).export(failingWriter());
            fail("Expected an IOException");
        } catch (IOException e) {
            assertEquals(MetroBundle.message("export.incomplete"), e.getMessage());
        }
    }

    private static OutputStream failingStream() {
        return new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("disk full");
            }
        };
    }

    public void testExportToAStreamKeepsTheOriginalFailure() {
        for (Exporter exporter : List.of(new CSVExporter(run("p")), new XMLExporter(run("p")))) {
            try {
                Exporter.export(exporter, failingStream());
                fail("Expected an IOException");
            } catch (IOException e) {
                assertEquals("disk full", e.getMessage());
            }
        }
    }

    public void testAFailedExportKeepsThePreviousFile() throws IOException {
        // no profile name: the export fails, after the destination was opened
        final MetricsRun broken = run((String) null);
        for (Exporter exporter : List.of(new CSVExporter(broken), new XMLExporter(broken))) {
            final Path target = Files.createTempFile("export", ".txt");
            Files.writeString(target, "previous");
            try {
                exporter.export(target.toString());
                fail("Expected the export to fail");
            } catch (RuntimeException expected) {
                // the failure itself
            }
            assertEquals("previous", Files.readString(target));
            Files.delete(target);
        }
    }

    public void testAnExportToAFileWritesUtf8() throws IOException {
        final Path target = Files.createTempFile("export", ".csv");
        try {
            new CSVExporter(run("perfil ñ")).export(target.toString());
            assertTrue(Files.readString(target, StandardCharsets.UTF_8).startsWith("perfil ñ,"));
        } finally {
            Files.delete(target);
        }
    }
}
