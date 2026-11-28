package stau.metro.ui.results;

import junit.framework.TestCase;

public class ExportActionTest extends TestCase {

    public void testKeepsTheExtensionOfASupportedFormat() {
        assertEquals("/tmp/metrics.xml", ExportAction.withExportExtension("/tmp/metrics.xml"));
        assertEquals("/tmp/metrics.csv", ExportAction.withExportExtension("/tmp/metrics.csv"));
    }

    public void testAddsCsvWhenTheNameHasNoSupportedExtension() {
        assertEquals("/tmp/metrics.csv", ExportAction.withExportExtension("/tmp/metrics"));
        assertEquals("/tmp/metrics.txt.csv", ExportAction.withExportExtension("/tmp/metrics.txt"));
    }

    // The platform's save dialog matches extensions without case
    public void testKeepsASupportedExtensionWrittenInAnotherCase() {
        assertEquals("/tmp/metrics.XML", ExportAction.withExportExtension("/tmp/metrics.XML"));
        assertEquals("/tmp/metrics.Csv", ExportAction.withExportExtension("/tmp/metrics.Csv"));
    }
}
