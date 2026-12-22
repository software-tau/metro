package stau.metro.ui.results;

import junit.framework.TestCase;
import stau.metro.baseline.Acceptances;
import stau.metro.export.CsvOptions;
import stau.metro.export.ExportContent;
import stau.metro.export.ExportFormat;
import stau.metro.export.CSVExporter;
import stau.metro.export.GitLabCodeQualityExporter;
import stau.metro.export.HtmlExporter;
import stau.metro.export.JsonExporter;
import stau.metro.export.SarifExporter;
import stau.metro.export.SonarIssuesExporter;
import stau.metro.export.SourceLocator;
import stau.metro.export.XMLExporter;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;

import java.util.List;

public class ExportActionTest extends TestCase {

    public void testKeepsTheExtensionOfASupportedFormat() {
        assertEquals("/tmp/metrics.xml", ExportAction.withExportExtension("/tmp/metrics.xml"));
        assertEquals("/tmp/metrics.csv", ExportAction.withExportExtension("/tmp/metrics.csv"));
        assertEquals("/tmp/metrics.html", ExportAction.withExportExtension("/tmp/metrics.html"));
        assertEquals("/tmp/metrics.json", ExportAction.withExportExtension("/tmp/metrics.json"));
        assertEquals("/tmp/metrics.sarif", ExportAction.withExportExtension("/tmp/metrics.sarif"));
        assertEquals("/tmp/metrics.sonar.json", ExportAction.withExportExtension("/tmp/metrics.sonar.json"));
        assertEquals("/tmp/m.codequality.json", ExportAction.withExportExtension("/tmp/m.codequality.json"));
    }

    public void testAddsCsvWhenTheNameHasNoSupportedExtension() {
        assertEquals("/tmp/metrics.csv", ExportAction.withExportExtension("/tmp/metrics"));
        assertEquals("/tmp/metrics.txt.csv", ExportAction.withExportExtension("/tmp/metrics.txt"));
    }

    /// MTR-109: the native save panel of macOS adds `.csv`, the first extension of its filter, to a name that
    /// already has the extension of another format
    public void testDropsTheCsvExtensionAddedToANameOfAnotherFormat() {
        assertEquals("/tmp/x.sarif", ExportAction.withExportExtension("/tmp/x.sarif.csv"));
        assertEquals("/tmp/x.json", ExportAction.withExportExtension("/tmp/x.json.csv"));
        assertEquals("/tmp/x.sonar.json", ExportAction.withExportExtension("/tmp/x.sonar.json.csv"));
        assertEquals("/tmp/x.codequality.json", ExportAction.withExportExtension("/tmp/x.codequality.json.csv"));
        assertEquals("/tmp/x.XML", ExportAction.withExportExtension("/tmp/x.XML.csv"));
        assertEquals("/tmp/x.csv", ExportAction.withExportExtension("/tmp/x.csv.csv"));
        assertEquals(ExportFormat.SARIF, ExportFormat.of(ExportAction.withExportExtension("/tmp/x.sarif.csv")));
        assertEquals(ExportFormat.JSON, ExportFormat.of(ExportAction.withExportExtension("/tmp/x.json.csv")));
        // a name that only looks like it: no other format before the .csv
        assertEquals("/tmp/x.txt.csv", ExportAction.withExportExtension("/tmp/x.txt.csv"));
        assertEquals("/tmp/sarif.csv", ExportAction.withExportExtension("/tmp/sarif.csv"));
    }

    public void testTheSaveDialogIsOfferedANameAfterTheProject() {
        assertEquals("commons-collections-metrics.csv", ExportAction.suggestedFileName("commons-collections"));
        assertEquals("metrics.csv", ExportAction.suggestedFileName(""));
        assertEquals(ExportFormat.CSV, ExportFormat.of(ExportAction.suggestedFileName("a.b")));
        assertFalse(ExportAction.suggestedFileName("a/b:c").contains("/"));
    }

    // The platform's save dialog matches extensions without case
    public void testKeepsASupportedExtensionWrittenInAnotherCase() {
        assertEquals("/tmp/metrics.XML", ExportAction.withExportExtension("/tmp/metrics.XML"));
        assertEquals("/tmp/metrics.Csv", ExportAction.withExportExtension("/tmp/metrics.Csv"));
        assertEquals("/tmp/metrics.HTML", ExportAction.withExportExtension("/tmp/metrics.HTML"));
        assertEquals("/tmp/metrics.Json", ExportAction.withExportExtension("/tmp/metrics.Json"));
    }

    public void testTheExtensionPicksTheFormat() {
        assertEquals(ExportFormat.HTML, ExportFormat.of("/tmp/m.html"));
        assertEquals(ExportFormat.HTML, ExportFormat.of("/tmp/m.HTML"));
        assertEquals(ExportFormat.XML, ExportFormat.of("/tmp/m.xml"));
        assertEquals(ExportFormat.JSON, ExportFormat.of("/tmp/m.json"));
        assertEquals(ExportFormat.JSON, ExportFormat.of("/tmp/m.JSON"));
        assertEquals(ExportFormat.CSV, ExportFormat.of("/tmp/m.csv"));
        assertEquals(ExportFormat.CSV, ExportFormat.of("/tmp/m"));
        assertEquals(ExportFormat.SARIF, ExportFormat.of("/tmp/m.sarif"));
        assertEquals(ExportFormat.SARIF, ExportFormat.of("/tmp/m.SARIF"));
        assertEquals(ExportFormat.SONAR, ExportFormat.of("/tmp/m.sonar.json"));
        assertEquals(ExportFormat.SONAR, ExportFormat.of("/tmp/m.Sonar.JSON"));
        assertEquals(ExportFormat.JSON, ExportFormat.of("/tmp/sonar.json/m.json"));
        assertEquals(ExportFormat.JSON, ExportFormat.of("/tmp/mysonar.json"));
        assertEquals(ExportFormat.CODE_QUALITY, ExportFormat.of("/tmp/m.codequality.json"));
        assertEquals(ExportFormat.CODE_QUALITY, ExportFormat.of("/tmp/m.CodeQuality.JSON"));
        assertEquals(ExportFormat.JSON, ExportFormat.of("/tmp/gl-code-quality-report.json"));
    }

    // The save dialog filters by the last extension only: .sonar.json files are among the .json ones
    public void testTheFilterOfTheSaveDialogHasEachLastExtensionOnce() {
        assertEquals(List.of("csv", "xml", "html", "json", "sarif"), List.of(ExportFormat.filterExtensions()));
    }

    public void testEachFormatHasItsExporter() {
        final MetricsRun run = new MetricsRun();
        final MetricsProfile profile = new MetricsProfile("p", List.of());
        final SourceLocator none = SourceLocator.NONE;
        for (ExportContent content : ExportContent.values()) {
            assertTrue(ExportFormat.HTML.exporter(run, profile, content, CsvOptions.DEFAULT, Acceptances.NONE, none)
                    instanceof HtmlExporter);
            assertTrue(ExportFormat.XML.exporter(run, profile, content, CsvOptions.DEFAULT, Acceptances.NONE, none)
                    instanceof XMLExporter);
            assertTrue(ExportFormat.JSON.exporter(run, profile, content, CsvOptions.DEFAULT, Acceptances.NONE, none)
                    instanceof JsonExporter);
            assertTrue(ExportFormat.CSV.exporter(run, profile, content, CsvOptions.DEFAULT, Acceptances.NONE, none)
                    instanceof CSVExporter);
            assertTrue(ExportFormat.SARIF.exporter(run, profile, content, CsvOptions.DEFAULT, Acceptances.NONE, none)
                    instanceof SarifExporter);
            assertTrue(ExportFormat.SONAR.exporter(run, profile, content, CsvOptions.DEFAULT, Acceptances.NONE, none)
                    instanceof SonarIssuesExporter);
            assertTrue(ExportFormat.CODE_QUALITY.exporter(run, profile, content, CsvOptions.DEFAULT, Acceptances.NONE,
                    none) instanceof GitLabCodeQualityExporter);
        }
    }
}
