package stau.metro.ui.results;

import junit.framework.TestCase;
import stau.metro.export.CSVExporter;
import stau.metro.export.HtmlExporter;
import stau.metro.export.XMLExporter;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;

import java.util.List;

public class ExportActionTest extends TestCase {

    public void testKeepsTheExtensionOfASupportedFormat() {
        assertEquals("/tmp/metrics.xml", ExportAction.withExportExtension("/tmp/metrics.xml"));
        assertEquals("/tmp/metrics.csv", ExportAction.withExportExtension("/tmp/metrics.csv"));
        assertEquals("/tmp/metrics.html", ExportAction.withExportExtension("/tmp/metrics.html"));
    }

    public void testAddsCsvWhenTheNameHasNoSupportedExtension() {
        assertEquals("/tmp/metrics.csv", ExportAction.withExportExtension("/tmp/metrics"));
        assertEquals("/tmp/metrics.txt.csv", ExportAction.withExportExtension("/tmp/metrics.txt"));
    }

    // The platform's save dialog matches extensions without case
    public void testKeepsASupportedExtensionWrittenInAnotherCase() {
        assertEquals("/tmp/metrics.XML", ExportAction.withExportExtension("/tmp/metrics.XML"));
        assertEquals("/tmp/metrics.Csv", ExportAction.withExportExtension("/tmp/metrics.Csv"));
        assertEquals("/tmp/metrics.HTML", ExportAction.withExportExtension("/tmp/metrics.HTML"));
    }

    public void testTheExtensionPicksTheFormat() {
        final MetricsRun run = new MetricsRun();
        final MetricsProfile profile = new MetricsProfile("p", List.of());
        assertTrue(ExportAction.exporterFor("/tmp/m.html", run, profile) instanceof HtmlExporter);
        assertTrue(ExportAction.exporterFor("/tmp/m.HTML", run, profile) instanceof HtmlExporter);
        assertTrue(ExportAction.exporterFor("/tmp/m.xml", run, profile) instanceof XMLExporter);
        assertTrue(ExportAction.exporterFor("/tmp/m.csv", run, profile) instanceof CSVExporter);
    }
}
