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
    }

    // A plain .json file is not the SonarQube issues: the name of the format says what it is
    public void testOnlyTheWholeDoubleExtensionTellsSonarQube() {
        assertNull(OutputFormat.forFileName("metrics.json"));
        assertNull(OutputFormat.forFileName("mysonar.json"));
        assertNull(OutputFormat.forFileName("build/x.sonar.json/metrics"));
        assertSame(OutputFormat.SONAR, OutputFormat.named("sonar"));
        assertSame(OutputFormat.SARIF, OutputFormat.named("SARIF"));
    }

    public void testNoExtensionTellsNothing() {
        assertNull(OutputFormat.forFileName("metrics"));
        assertNull(OutputFormat.forFileName("metrics.txt"));
        assertNull(OutputFormat.forFileName("metrics."));
        // a dot in a directory name is not an extension
        assertNull(OutputFormat.forFileName("reports.csv/metrics"));
        assertNull(OutputFormat.forFileName("reports.csv\\metrics"));
    }
}
