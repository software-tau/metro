package stau.metro.export;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;
import stau.metro.testutil.TestMetric;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// The variants of the exports that write less than everything: only the rows the tables show and only the Summary,
/// in CSV, XML and HTML (JSON has its own tests).
public class ExportContentTest extends BasePlatformTestCase {

    private static final Metric COMPLEXITY = new TestMetric("Cx", "Complexity of the method", "CX", MetricLevel.METHOD);
    private static final Metric SIZE = new TestMetric("Sz", "Size of the class", "SZ", MetricLevel.CLASS);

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

    private static String text(Exporter exporter) {
        try {
            final StringWriter out = new StringWriter();
            try (PrintWriter writer = new PrintWriter(out)) {
                exporter.export(writer);
            }
            return out.toString();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static String text(ExportFormat format, ExportContent content, boolean onlyWarnings) {
        final MetricsRun run = sampleRun();
        final MetricsRun toExport = content.runToExport(run, shownRows(run, null, onlyWarnings));
        return text(format.exporter(toExport, profile(), content, CsvOptions.DEFAULT, Acceptances.NONE,
                SourceLocator.NONE));
    }

    // The elements each table shows: every one, or those with a warning (the tables are built by the view, which
    // ExportRequestTest exercises)
    private static Map<MetricLevel, List<String>> shownRows(MetricsRun run, MetricsRun snapshot, boolean onlyWarnings) {
        final MetricsRun shown = onlyWarnings ? run.filterRowsWithoutWarnings(profile(), snapshot) : run;
        final Map<MetricLevel, List<String>> rows = new EnumMap<>(MetricLevel.class);
        for (MetricLevel level : MetricLevel.values()) {
            rows.put(level, List.of(shown.getResults(level).getMeasuredObjects()));
        }
        return rows;
    }

    // ---- what run the tables show

    public void testTheRowsShownAreTheWholeRunWhenTheTablesShowEveryRow() {
        final MetricsRun run = sampleRun();

        final MetricsRun shown = ExportContent.SHOWN_ROWS.runToExport(run, shownRows(run, null, false));
        for (MetricLevel level : MetricLevel.values()) {
            assertEquals(List.of(run.getResults(level).getMeasuredObjects()),
                    List.of(shown.getResults(level).getMeasuredObjects()));
        }
    }

    public void testTheRowsShownAreThoseOfTheTablesWhateverHidesTheOthers() {
        final MetricsRun shown = ExportContent.SHOWN_ROWS.runToExport(sampleRun(),
                Map.of(MetricLevel.METHOD, List.of("p.Big.fine()", "p.Big.gone()")));

        assertEquals(List.of("p.Big.fine()"), List.of(shown.getResults(MetricLevel.METHOD).getMeasuredObjects()));
        assertEquals(0, shown.getResults(MetricLevel.CLASS).getMeasuredObjects().length);
    }

    public void testTheRowsShownAreThoseWithAWarningWhenTheTablesShowOnlyThose() {
        final MetricsRun shown = ExportContent.SHOWN_ROWS.runToExport(sampleRun(), shownRows(sampleRun(), null, true));

        assertEquals(List.of("p.Big.broken()", "p.Big.slow()"),
                List.of(shown.getResults(MetricLevel.METHOD).getMeasuredObjects()));
        assertEquals(0, shown.getResults(MetricLevel.CLASS).getMeasuredObjects().length);
        assertEquals("Mine", shown.getProfileName());
        assertEquals("shop", shown.getProjectName());
    }

    public void testTheRowsShownKeepTheRowsWithAWarningInTheSnapshotToo() {
        final MetricsRun snapshot = new MetricsRun();
        snapshot.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.Big.fine()", 25.0);

        final MetricsRun shown = ExportContent.SHOWN_ROWS.runToExport(sampleRun(), shownRows(sampleRun(), snapshot, true));

        assertEquals(List.of("p.Big.broken()", "p.Big.fine()", "p.Big.slow()"),
                List.of(shown.getResults(MetricLevel.METHOD).getMeasuredObjects()));
    }

    public void testEverythingAndTheSummaryLookAtTheWholeRun() {
        final MetricsRun run = sampleRun();

        assertSame(run, ExportContent.ALL.runToExport(run, shownRows(run, null, true)));
        assertSame(run, ExportContent.SUMMARY.runToExport(run, shownRows(run, null, true)));
    }

    // ---- CSV

    public void testCsvOfEverythingIsAsItWasWithOrWithoutTheContentGiven() {
        final String before = text(new CSVExporter(sampleRun(), CsvOptions.DEFAULT));

        assertEquals(before, text(ExportFormat.CSV, ExportContent.ALL, true));
        assertEquals(before, text(ExportFormat.CSV, ExportContent.ALL, false));
    }

    public void testCsvOfTheRowsShownHasOnlyThoseRows() {
        final String csv = text(ExportFormat.CSV, ExportContent.SHOWN_ROWS, true);

        assertTrue(csv, csv.contains("p.Big.slow(),12"));
        assertTrue(csv, csv.contains("p.Big.broken(),31"));
        assertFalse(csv, csv.contains("p.Big.fine()"));
        assertFalse(csv, csv.contains("p.Small"));
        assertFalse(csv, csv.contains("Class,"));
    }

    public void testCsvOfTheRowsShownIsTheWholeTablesWhenTheyShowEveryRow() {
        assertEquals(text(ExportFormat.CSV, ExportContent.ALL, false), text(ExportFormat.CSV, ExportContent.SHOWN_ROWS, false));
    }

    public void testCsvOfTheSummaryHasALinePerCrossingWorstFirstAndNoTables() {
        final List<String> lines = text(ExportFormat.CSV, ExportContent.SUMMARY, false).lines().toList();

        assertTrue(lines.get(0), lines.get(0).startsWith("Mine,"));
        assertEquals("Element,Level,Metric,Severity,Value,Side,Limit,Excess", lines.get(1));
        assertEquals("p.Big.broken(),Method,Cx,error,31,above,20,0.55", lines.get(2));
        assertEquals("p.Big.slow(),Method,Cx,warning,12,above,10,0.2", lines.get(3));
        assertEquals(List.of("", ""), List.of(lines.get(4), lines.get(lines.size() - 1)));
        assertEquals(5, lines.size());
    }

    public void testCsvOfTheSummaryUsesTheSeparatorAndQuotesWhatNeedsIt() {
        final MetricsRun run = sampleRun();
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.Big.odd(Map<A, B>)", 40.0);

        final String csv = text(new CSVExporter(run, new CsvOptions(CsvSeparator.SEMICOLON, false, true),
                ExportContent.SUMMARY, profile()));

        assertTrue(csv, csv.contains("Element;Level;Metric;Severity;Value;Side;Limit;Excess"));
        assertTrue(csv, csv.contains("p.Big.odd(Map<A, B>);Method;Cx;error;40;above;20;1"));
        final String comma = text(new CSVExporter(run, CsvOptions.DEFAULT, ExportContent.SUMMARY, profile()));
        assertTrue(comma, comma.contains("\"p.Big.odd(Map<A, B>)\",Method,Cx,error,40,above,20,1"));
    }

    public void testCsvOfTheSummaryWithoutHotSpotsHasOnlyTheHeader() {
        final MetricInstance size = new MetricInstance(SIZE);
        size.setEnabled(true);

        final String csv = text(new CSVExporter(sampleRun(), CsvOptions.DEFAULT, ExportContent.SUMMARY,
                new MetricsProfile("Mine", List.of(size))));

        assertEquals(3, csv.lines().count());
        assertTrue(csv, csv.contains("Element,Level,Metric,Severity,Value,Side,Limit,Excess"));
    }

    public void testCsvOfTheSummaryNeedsTheProfile() {
        try {
            new CSVExporter(sampleRun(), CsvOptions.DEFAULT, ExportContent.SUMMARY, null);
            fail("Expected an IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // the Summary is the hot spots of a profile
        }
    }

    public void testCsvOfEveryContentIsTheSameInEveryLanguage() {
        for (ExportContent content : ExportContent.values()) {
            for (CsvSeparator separator : CsvSeparator.values()) {
                final CsvOptions options = new CsvOptions(separator, true, true);
                final String english = english(() -> text(new CSVExporter(sampleRun(), options, content, profile())));
                final String spanish = spanish(() -> text(new CSVExporter(sampleRun(), options, content, profile())));
                assertEquals(content + " " + separator, english, spanish);
            }
        }
    }

    // ---- XML

    public void testXmlOfEverythingHasNoContentAttributeAndIsAsItWas() {
        final String before = text(new XMLExporter(sampleRun()));

        assertEquals(before, text(ExportFormat.XML, ExportContent.ALL, true));
        assertFalse(before, before.contains("content="));
    }

    public void testXmlOfTheRowsShownHasOnlyThoseRowsAndSaysSo() {
        final String xml = text(ExportFormat.XML, ExportContent.SHOWN_ROWS, true);

        assertTrue(xml, xml.contains(" content=\"shown-rows\">"));
        assertTrue(xml, xml.contains("<VALUE measured=\"p.Big.slow()\" value=\"12.0\"/>"));
        assertFalse(xml, xml.contains("p.Big.fine()"));
        assertFalse(xml, xml.contains("p.Small"));
        assertFalse(xml, xml.contains("category=\"Class\""));
    }

    public void testXmlOfTheSummaryHasTheHotSpotsAndNoMetrics() {
        final String xml = text(ExportFormat.XML, ExportContent.SUMMARY, false);

        assertTrue(xml, xml.contains(" content=\"summary\">"));
        assertFalse(xml, xml.contains("<METRIC "));
        assertFalse(xml, xml.contains("<VALUE"));
        final int broken = xml.indexOf("<HOTSPOT category=\"Method\" measured=\"p.Big.broken()\" severity=\"error\">");
        final int slow = xml.indexOf("<HOTSPOT category=\"Method\" measured=\"p.Big.slow()\" severity=\"warning\">");
        assertTrue(xml, broken >= 0 && slow > broken);
        assertTrue(xml, xml.contains("<CROSSING id=\"Cx\" abbreviation=\"CX\" value=\"31.0\" severity=\"error\" "
                + "side=\"above\" limit=\"20.0\" excess=\"0.55\"/>"));
        assertEquals(2, xml.split("</HOTSPOT>", -1).length - 1);
        assertTrue(xml, xml.trim().endsWith("</METRICS>"));
    }

    public void testXmlOfTheSummaryEscapesWhatItWrites() {
        final MetricsRun run = sampleRun();
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.Big.odd(Map<A, \"B\">)", 40.0);

        final String xml = text(new XMLExporter(run, ExportContent.SUMMARY, profile()));

        assertTrue(xml, xml.contains("measured=\"p.Big.odd(Map&lt;A, &quot;B&quot;&gt;)\""));
    }

    public void testXmlOfTheSummaryNeedsTheProfile() {
        try {
            new XMLExporter(sampleRun(), ExportContent.SUMMARY, null);
            fail("Expected an IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // the Summary is the hot spots of a profile
        }
    }

    public void testXmlOfTheSummaryDiffersByLanguageInNothing() {
        final String english = english(() -> text(new XMLExporter(sampleRun(), ExportContent.SUMMARY, profile())));
        final String spanish = spanish(() -> text(new XMLExporter(sampleRun(), ExportContent.SUMMARY, profile())));

        assertEquals(english, spanish);
    }

    // ---- HTML

    public void testHtmlOfEverythingHasTheSummaryTheTablesAndNoContentLine() {
        final String html = english(() -> text(ExportFormat.HTML, ExportContent.ALL, true));

        assertTrue(html, html.contains("<h2 id=\"summary\">Summary</h2>"));
        assertTrue(html, html.contains("<h2 id=\"level-method\">Method metrics</h2>"));
        assertFalse(html, html.contains("<dt>Content</dt>"));
    }

    public void testHtmlOfTheRowsShownHasOnlyThoseRowsAndNoSummary() {
        final String html = english(() -> text(ExportFormat.HTML, ExportContent.SHOWN_ROWS, true));

        assertFalse(html, html.contains("id=\"summary\""));
        assertFalse(html, html.contains("href=\"#summary\""));
        assertTrue(html, html.contains("<dt>Content</dt><dd>Only the rows shown in the tables</dd>"));
        assertTrue(html, html.contains("<h2 id=\"level-method\">Method metrics</h2>"));
        assertTrue(html, html.contains("<th scope=\"row\">p.Big.slow()</th>"));
        assertFalse(html, html.contains("p.Big.fine()"));
        assertFalse(html, html.contains("id=\"level-class\""));
    }

    public void testHtmlOfTheSummaryHasNoTables() {
        final String html = english(() -> text(ExportFormat.HTML, ExportContent.SUMMARY, false));

        assertTrue(html, html.contains("<h2 id=\"summary\">Summary</h2>"));
        assertTrue(html, html.contains("<dt>Content</dt><dd>Only the Summary</dd>"));
        // the methods are listed under their class, by their short name
        assertTrue(html, html.contains("<th scope=\"row\" class=\"child\">broken()</th>"));
        assertFalse(html, html.contains("fine()"));
        assertFalse(html, html.contains("id=\"level-"));
        assertFalse(html, html.contains("<tfoot>"));
    }

    public void testHtmlSaysWhichContentItHasInTheLanguageOfThePlugin() {
        final String html = spanish(() -> text(ExportFormat.HTML, ExportContent.SUMMARY, false));

        assertTrue(html, html.contains("<dt>Contenido</dt><dd>Solo el Resumen</dd>"));
    }

    // ---- with real metrics

    public void testTheSummaryOfARatioWritesFractions() {
        final MetricInstance ratio = new MetricInstance(ClassMetrics.PERCENT_METHODS_JAVADOCED);
        ratio.setEnabled(true);
        ratio.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(50));
        ratio.setThreshold(Side.BELOW, ThresholdLevel.ERROR, ThresholdSetting.OFF);
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "a.B", 1.0, 4.0);

        final String csv = text(new CSVExporter(run, CsvOptions.DEFAULT, ExportContent.SUMMARY,
                new MetricsProfile("p", List.of(ratio))));

        assertTrue(csv, csv.contains("a.B,Class," + ClassMetrics.PERCENT_METHODS_JAVADOCED.getId()
                + ",warning,0.25,below,0.5,0.5"));
    }
}
