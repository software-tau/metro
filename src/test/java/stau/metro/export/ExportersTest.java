package stau.metro.export;

import com.intellij.openapi.util.JDOMUtil;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jdom.Element;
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

import java.io.ByteArrayOutputStream;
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

    // A PrintWriter takes its line separator from the system: this one is a Windows one, as the writer of a Windows
    // runner is. Setting the line.separator property would change nothing, the JDK reads it once
    private static String exportOnWindows(Exporter exporter) throws IOException {
        final StringWriter out = new StringWriter();
        try (PrintWriter writer = new PrintWriter(out) {
            @Override
            public void println() {
                write("\r\n");
            }
        }) {
            exporter.export(writer);
        }
        return out.toString();
    }

    // MTR-156: the reports that are versioned or compared in CI are the same bytes on every system
    public void testCsvAndXmlLinesEndInLineFeedWhateverTheSystemSeparator() throws IOException {
        final String csv = exportOnWindows(new CSVExporter(runWithARatio()));
        assertFalse(csv, csv.contains("\r"));
        assertTrue(csv, csv.contains("\n\n"));
        final String xml = exportOnWindows(new XMLExporter(runWithARatio()));
        assertFalse(xml, xml.contains("\r"));
        assertTrue(xml, xml.endsWith("</METRICS>\n"));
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

    // XML 1.0 has no way to write them, and a file with one cannot be read
    public void testXmlReplacesTheCharactersThatXmlDoesNotAllow() throws Exception {
        final MetricsRun run = run("a\u0001b\uFFFF");
        run.getResults(MetricLevel.CLASS).postValue(STRANGE_METRIC, "p.\u001B[1m\uD800<\uD83D\uDE00>\u00E9", 2.0);

        final String xml = export(new XMLExporter(run));

        assertTrue(xml, xml.contains("profile=\"a\uFFFDb\uFFFD\""));
        final Element metric = JDOMUtil.load(xml).getChild("METRIC");
        assertEquals(List.of("a.B", "p.\uFFFD[1m\uFFFD<\uD83D\uDE00>\u00E9"), metric.getChildren("VALUE").stream()
                .map(value -> value.getAttributeValue("measured")).toList());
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

        assertTrue(xml, xml.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + "\n"
                + "<METRICS "));
        final String root = xml.substring(xml.indexOf("<METRICS "), xml.indexOf('>', xml.indexOf("<METRICS ")));
        assertTrue(root, root.contains(" profile=\"p\""));
        assertTrue(root, root.contains(" project=\"proj\""));
        assertTrue(root, root.contains(" scope=\"whole project\""));
        assertTrue(root, root.matches(".* version=\"[^\"]+\".*"));
    }

    private static MetricsRun runWithARatio() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        final MetricsResult classes = run.getResults(MetricLevel.CLASS);
        classes.postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "a.B", 1.0, 4.0);
        classes.postValue(ClassMetrics.AVERAGE_OPERATION_PARAMETERS, "a.B", 2.5);
        return run;
    }

    private static String export(MetricsRun run, CsvOptions options) {
        return exportUnchecked(new CSVExporter(run, options));
    }

    private static List<String> lines(String text) {
        return text.lines().toList();
    }

    public void testTheHeaderOfARatioSaysItIsAFraction() {
        final List<String> lines = lines(export(runWithARatio(), CsvOptions.DEFAULT));

        final String ratio = ClassMetrics.PERCENT_METHODS_JAVADOCED.getAbbreviation();
        final String average = ClassMetrics.AVERAGE_OPERATION_PARAMETERS.getAbbreviation();
        final String header = lines.get(1);
        assertTrue(header, header.contains("," + CSVExporter.escape(ratio + " (fraction)")));
        assertFalse(header, header.contains(average + " (fraction)"));
        // the value is the fraction, 0.25, and not the 25% of the tool window
        assertTrue(lines.toString(), lines.get(3).contains("0.25"));
    }

    public void testTheDefaultOptionsAreACommaNoBomAndTheIds() {
        assertEquals(new CsvOptions(CsvSeparator.COMMA, false, true), CsvOptions.DEFAULT);
        assertEquals(export(runWithARatio(), CsvOptions.DEFAULT), exportUnchecked(new CSVExporter(runWithARatio())));
    }

    // The second header line holds the ids; the first line and the data lines are as before
    public void testTheIdsLineGoesUnderTheHeaderAndCanBeTurnedOff() {
        final MetricsRun run = runWithARatio();
        final List<String> lines = lines(export(run, new CsvOptions(CsvSeparator.COMMA, false, true)));
        final List<String> plain = lines(export(run, new CsvOptions(CsvSeparator.COMMA, false, false)));

        assertEquals(plain.size() + 1, lines.size());
        assertEquals(plain.get(0), lines.get(0));
        assertEquals(plain.get(1), lines.get(1));
        assertEquals("id," + ClassMetrics.PERCENT_METHODS_JAVADOCED.getId() + ","
                + ClassMetrics.AVERAGE_OPERATION_PARAMETERS.getId(), lines.get(2));
        assertEquals(plain.subList(2, plain.size()), lines.subList(3, lines.size()));
        assertFalse(plain.toString(), plain.toString().contains(ClassMetrics.AVERAGE_OPERATION_PARAMETERS.getId()));
    }

    public void testASemicolonSeparatesFieldsAndAFieldWithOneIsQuoted() {
        final MetricsRun run = run("mine; really");
        run.getResults(MetricLevel.CLASS).postValue(STRANGE_METRIC, "a.C;D", 3.0);

        final List<String> lines = lines(export(run, new CsvOptions(CsvSeparator.SEMICOLON, false, true)));

        assertTrue(lines.get(0), lines.get(0).startsWith("\"mine; really\";"));
        assertEquals("Class;S<W>", lines.get(1));
        assertEquals("id;Strange", lines.get(2));
        assertTrue(lines.toString(), lines.contains("\"a.C;D\";3"));
        assertTrue(lines.toString(), lines.contains("a.B;1"));
    }

    public void testOnlyTheSeparatorInUseForcesQuotes() {
        assertEquals("a,b", CSVExporter.escape("a,b", ';'));
        assertEquals("\"a;b\"", CSVExporter.escape("a;b", ';'));
        assertEquals("\"a\"\"b\"", CSVExporter.escape("a\"b", ';'));
        assertEquals("'=1,2", CSVExporter.escape("=1,2", ';'));
        assertEquals("\"'=1;2\"", CSVExporter.escape("=1;2", ';'));
    }

    public void testATabSeparatesFieldsAndAFieldWithATabIsQuoted() {
        final MetricsRun run = run("p");
        run.getResults(MetricLevel.CLASS).postValue(STRANGE_METRIC, "a\tD", 3.0);

        final List<String> lines = lines(export(run, new CsvOptions(CsvSeparator.TAB, false, true)));

        assertEquals("Class\tS<W>", lines.get(1));
        assertEquals("id\tStrange", lines.get(2));
        assertTrue(lines.toString(), lines.contains("\"a\tD\"\t3"));
        assertEquals("\"a\tb\"", CSVExporter.escape("a\tb", '\t'));
        // a leading tab is also a formula guard
        assertEquals("\"'\ta\"", CSVExporter.escape("\ta", '\t'));
    }

    public void testTheByteOrderMarkIsOptionalAndGoesFirst() throws IOException {
        final MetricsRun run = run("p");
        final byte[] without = exportBytes(run, new CsvOptions(CsvSeparator.COMMA, false, false));
        final byte[] with = exportBytes(run, new CsvOptions(CsvSeparator.COMMA, true, false));

        assertEquals('p', without[0]);
        assertEquals(without.length + 3, with.length);
        assertEquals((byte) 0xEF, with[0]);
        assertEquals((byte) 0xBB, with[1]);
        assertEquals((byte) 0xBF, with[2]);
        assertEquals("p,", new String(with, 3, 2, StandardCharsets.UTF_8));
    }

    private static byte[] exportBytes(MetricsRun run, CsvOptions options) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        Exporter.export(new CSVExporter(run, options), out);
        return out.toByteArray();
    }

    public void testAFileWithTheBomKeepsTheAccents() throws IOException {
        final Path target = Files.createTempFile("export", ".csv");
        try {
            new CSVExporter(run("perfil ñ"), new CsvOptions(CsvSeparator.SEMICOLON, true, true))
                    .export(target.toString());
            final byte[] bytes = Files.readAllBytes(target);
            assertEquals((byte) 0xEF, bytes[0]);
            assertTrue(new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8).startsWith("perfil ñ;"));
        } finally {
            Files.delete(target);
        }
    }

    public void testEveryOptionGivesTheSameTextInEveryLanguage() {
        final MetricsRun run = runWithARatio();
        for (CsvSeparator separator : CsvSeparator.values()) {
            for (boolean bom : new boolean[]{false, true}) {
                for (boolean ids : new boolean[]{false, true}) {
                    final CsvOptions options = new CsvOptions(separator, bom, ids);
                    final String english = StauLocale.withOverride(Locale.ENGLISH, () -> export(run, options));
                    final String spanish = StauLocale.withOverride(StauLocale.SPANISH, () -> export(run, options));
                    assertEquals(options.toString(), english, spanish);
                    assertTrue(options.toString(), english.contains(" (fraction)"));
                }
            }
        }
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
        assertTrue(csv, csv.contains("\"p.KKt.m(Map<String, Int>, (Int) -> Unit)\",1" + "\n"));

        final String xml = export(new XMLExporter(run));
        assertTrue(xml, xml.contains("measured=\"p.KKt.m(Map&lt;String, Int&gt;, (Int) -&gt; Unit)\""));
    }

    public void testCsvHeaderEscapesTheTimestamp() throws IOException {
        final MetricsRun run = run("mine, really");

        final String csv = export(new CSVExporter(run));

        // The timestamp contains a comma: the first line still has two fields
        final String firstLine = csv.substring(0, csv.indexOf('\n'));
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
