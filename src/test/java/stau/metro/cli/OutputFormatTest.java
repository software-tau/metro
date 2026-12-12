package stau.metro.cli;

import junit.framework.TestCase;

public class OutputFormatTest extends TestCase {

    public void testEveryFormatIsFoundByItsName() {
        for (OutputFormat format : OutputFormat.values()) {
            assertSame(format, OutputFormat.named(format.formatName()));
            assertSame(format, OutputFormat.named(format.formatName().toUpperCase()));
        }
        assertNull(OutputFormat.named("met"));
        assertNull(OutputFormat.named(""));
    }

    public void testTheExtensionTellsTheFormat() {
        assertSame(OutputFormat.CSV, OutputFormat.forFileName("metrics.csv"));
        assertSame(OutputFormat.XML, OutputFormat.forFileName("build/reports/metrics.XML"));
        assertSame(OutputFormat.HTML, OutputFormat.forFileName("metrics.html"));
        assertSame(OutputFormat.HTML, OutputFormat.forFileName("metrics.htm"));
        assertSame(OutputFormat.SNAPSHOT, OutputFormat.forFileName("C:\\ci\\baseline.met"));
        assertSame(OutputFormat.SARIF, OutputFormat.forFileName("build/metrics.sarif"));
        assertSame(OutputFormat.SONAR, OutputFormat.forFileName("build/metrics.sonar.json"));
        assertSame(OutputFormat.SONAR, OutputFormat.forFileName("build/metrics.Sonar.JSON"));
        assertSame(OutputFormat.JSON, OutputFormat.forFileName("build/metrics.json"));
        assertSame(OutputFormat.MARKDOWN, OutputFormat.forFileName("build/summary.md"));
        assertSame(OutputFormat.MARKDOWN, OutputFormat.forFileName("build/summary.Markdown"));
    }

    // A plain .json file is the JSON export, not the SonarQube issues: the longer extension wins, whole
    public void testOnlyTheWholeDoubleExtensionTellsSonarQube() {
        assertSame(OutputFormat.JSON, OutputFormat.forFileName("metrics.json"));
        assertSame(OutputFormat.JSON, OutputFormat.forFileName("mysonar.json"));
        assertSame(OutputFormat.JSON, OutputFormat.forFileName("sonar.json"));
        assertSame(OutputFormat.SONAR, OutputFormat.forFileName("x.sonar.json"));
        assertNull(OutputFormat.forFileName("build/x.sonar.json/metrics"));
        assertSame(OutputFormat.JSON, OutputFormat.named("json"));
        assertSame(OutputFormat.MARKDOWN, OutputFormat.named("Markdown"));
        assertSame(OutputFormat.SONAR, OutputFormat.named("sonar"));
        assertSame(OutputFormat.SARIF, OutputFormat.named("SARIF"));
    }

    public void testNoExtensionTellsNothing() {
        assertNull(OutputFormat.forFileName("metrics"));
        assertNull(OutputFormat.forFileName("metrics.txt"));
        assertNull(OutputFormat.forFileName("metrics."));
        assertNull(OutputFormat.forFileName("metrics.mdx"));
        // a dot in a directory name is not an extension
        assertNull(OutputFormat.forFileName("reports.csv/metrics"));
        assertNull(OutputFormat.forFileName("reports.csv\\metrics"));
    }
}
