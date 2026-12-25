package stau.metro.ui.results;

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
import stau.metro.testutil.PlainTestCase;
import stau.metro.ui.results.ExportAction.Target;

import java.util.List;

public class ExportActionTest extends PlainTestCase {

    public void testTheExtensionOfTheFormatChosenIsKept() {
        for (ExportFormat format : ExportFormat.values()) {
            final String fileName = "/tmp/metrics." + format.extension();
            assertEquals(new Target(fileName, format), Target.of(fileName, format));
        }
    }

    public void testANameWithoutAKnownExtensionGetsTheOneOfTheFormatChosen() {
        assertEquals(new Target("/tmp/metrics.csv", ExportFormat.CSV),
                Target.of("/tmp/metrics", ExportFormat.CSV));
        assertEquals(new Target("/tmp/metrics.txt.csv", ExportFormat.CSV),
                Target.of("/tmp/metrics.txt", ExportFormat.CSV));
        assertEquals(new Target("/tmp/metrics.html", ExportFormat.HTML),
                Target.of("/tmp/metrics", ExportFormat.HTML));
        assertEquals(new Target("/tmp/metrics.sonar.json", ExportFormat.SONAR),
                Target.of("/tmp/metrics", ExportFormat.SONAR));
    }

    /// Typing the name of another format has worked since before the list of formats, and still does
    public void testAnotherKnownExtensionTypedIsTheFormat() {
        assertEquals(new Target("/tmp/m.xml", ExportFormat.XML), Target.of("/tmp/m.xml", ExportFormat.CSV));
        assertEquals(new Target("/tmp/m.csv", ExportFormat.CSV), Target.of("/tmp/m.csv", ExportFormat.SARIF));
        assertEquals(new Target("/tmp/m.sonar.json", ExportFormat.SONAR),
                Target.of("/tmp/m.sonar.json", ExportFormat.JSON));
        assertEquals(new Target("/tmp/m.sonar.json", ExportFormat.SONAR),
                Target.of("/tmp/m.sonar.json", ExportFormat.CODE_QUALITY));
        assertEquals(new Target("/tmp/m.json", ExportFormat.JSON), Target.of("/tmp/m.json", ExportFormat.HTML));
    }

    /// The report of GitLab is often `gl-code-quality-report.json`: `.json` alone does not say which JSON it is
    public void testAPlainJsonNameKeepsTheFormatChosen() {
        assertEquals(new Target("/tmp/gl-code-quality-report.json", ExportFormat.CODE_QUALITY),
                Target.of("/tmp/gl-code-quality-report.json", ExportFormat.CODE_QUALITY));
        assertEquals(new Target("/tmp/issues.JSON", ExportFormat.SONAR),
                Target.of("/tmp/issues.JSON", ExportFormat.SONAR));
        assertEquals(new Target("/tmp/m.json", ExportFormat.JSON), Target.of("/tmp/m.json", ExportFormat.JSON));
    }

    /// MTR-109: the native save panel of macOS adds the extension of the filter, `.csv`, to a name that already has
    /// the extension of another format
    public void testDropsTheExtensionThePanelAddedToANameOfAnotherFormat() {
        assertEquals(new Target("/tmp/x.sarif", ExportFormat.SARIF), Target.of("/tmp/x.sarif.csv", ExportFormat.CSV));
        assertEquals(new Target("/tmp/x.json", ExportFormat.JSON), Target.of("/tmp/x.json.csv", ExportFormat.CSV));
        assertEquals(new Target("/tmp/x.sonar.json", ExportFormat.SONAR),
                Target.of("/tmp/x.sonar.json.csv", ExportFormat.CSV));
        assertEquals(new Target("/tmp/x.codequality.json", ExportFormat.CODE_QUALITY),
                Target.of("/tmp/x.codequality.json.csv", ExportFormat.CSV));
        assertEquals(new Target("/tmp/x.XML", ExportFormat.XML), Target.of("/tmp/x.XML.csv", ExportFormat.CSV));
        assertEquals(new Target("/tmp/x.csv", ExportFormat.CSV), Target.of("/tmp/x.csv.csv", ExportFormat.CSV));
        assertEquals(new Target("/tmp/x.sarif", ExportFormat.SARIF),
                Target.of("/tmp/x.sarif.json", ExportFormat.SONAR));
        // a name that only looks like it: no other format before the .csv
        assertEquals(new Target("/tmp/x.txt.csv", ExportFormat.CSV),
                Target.of("/tmp/x.txt.csv", ExportFormat.CSV));
        assertEquals(new Target("/tmp/sarif.csv", ExportFormat.CSV), Target.of("/tmp/sarif.csv", ExportFormat.CSV));
    }

    public void testTheSaveDialogIsOfferedANameAfterTheProjectAndTheFormat() {
        assertEquals("commons-collections-metrics.csv",
                ExportAction.suggestedFileName("commons-collections", ExportFormat.CSV));
        assertEquals("commons-collections-metrics.codequality.json",
                ExportAction.suggestedFileName("commons-collections", ExportFormat.CODE_QUALITY));
        assertEquals("metrics.html", ExportAction.suggestedFileName("", ExportFormat.HTML));
        for (ExportFormat format : ExportFormat.values()) {
            assertEquals(format, ExportFormat.of(ExportAction.suggestedFileName("a.b", format)));
        }
        assertFalse(ExportAction.suggestedFileName("a/b:c", ExportFormat.CSV).contains("/"));
    }

    // The platform's save dialog matches extensions without case
    public void testKeepsASupportedExtensionWrittenInAnotherCase() {
        assertEquals(new Target("/tmp/metrics.XML", ExportFormat.XML),
                Target.of("/tmp/metrics.XML", ExportFormat.XML));
        assertEquals(new Target("/tmp/metrics.Csv", ExportFormat.CSV),
                Target.of("/tmp/metrics.Csv", ExportFormat.CSV));
        assertEquals(new Target("/tmp/metrics.HTML", ExportFormat.HTML),
                Target.of("/tmp/metrics.HTML", ExportFormat.CSV));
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
    public void testTheFilterOfTheSaveDialogHasTheLastExtensionOfTheFormat() {
        assertEquals("csv", ExportFormat.CSV.filterExtension());
        assertEquals("sarif", ExportFormat.SARIF.filterExtension());
        assertEquals("json", ExportFormat.JSON.filterExtension());
        assertEquals("json", ExportFormat.SONAR.filterExtension());
        assertEquals("json", ExportFormat.CODE_QUALITY.filterExtension());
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
