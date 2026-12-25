package stau.metro.export;

import com.intellij.openapi.util.JDOMUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jdom.Element;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.BaselineXml;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.ProfileTransfer;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsRun;
import stau.metro.run.SnapshotFile;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// A percentage is written with a space in Spanish only for people to read: what a program reads is the same in every
/// language, in each export and in the files of the plugin, over the run of [SarifExporterTest], with a class that has
/// a quarter of its methods documented and a threshold of 50 %.
public class PercentagesInFilesTest extends BasePlatformTestCase {

    private static final Metric JAVADOCED = ClassMetrics.PERCENT_METHODS_JAVADOCED;
    private static final String NO_BREAK_SPACE = "\u00A0";

    private static String export(ExportFormat format, ExportContent content, MetricsRun run) {
        final StringWriter out = new StringWriter();
        try (PrintWriter writer = new PrintWriter(out)) {
            format.exporter(run, SarifExporterTest.profile(), content, CsvOptions.DEFAULT, Acceptances.NONE,
                    SarifExporterTest.locator()).export(writer);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        return out.toString();
    }

    // The names of the metrics follow the language of the plugin in the XML
    private static String withoutNames(String text) {
        return text.replaceAll(" name=\"[^\"]*\"", "");
    }

    public void testEveryExportForAProgramIsTheSameInSpanish() {
        final MetricsRun run = SarifExporterTest.sampleRun();
        for (final ExportFormat format : ExportFormat.values()) {
            if (format == ExportFormat.HTML) {
                continue;
            }
            for (final ExportContent content : ExportContent.values()) {
                final String inEnglish = english(() -> export(format, content, run));
                final String inSpanish = spanish(() -> export(format, content, run));
                assertEquals(format + " " + content, withoutNames(inEnglish), withoutNames(inSpanish));
                assertFalse(format + " " + content, inSpanish.contains(NO_BREAK_SPACE));
            }
        }
        // the issues tell the value in a message, which is always in English
        assertTrue(spanish(() -> export(ExportFormat.SARIF, ExportContent.ALL, run)).contains(" is 25%, below the "));
    }

    public void testTheHtmlReportIsForPeople() {
        final MetricsRun run = SarifExporterTest.sampleRun();
        assertTrue(english(() -> export(ExportFormat.HTML, ExportContent.ALL, run)).contains("25.00%"));
        final String inSpanish = spanish(() -> export(ExportFormat.HTML, ExportContent.ALL, run));
        assertTrue(inSpanish, inSpanish.contains("25,00" + NO_BREAK_SPACE + "%"));
        assertFalse(inSpanish, inSpanish.contains("25,00%"));
    }

    public void testASnapshotIsTheSameAndIsReadInBothLanguages() throws IOException {
        final MetricsRun run = SarifExporterTest.sampleRun();
        final Path inEnglish = temporary(".met");
        final Path inSpanish = temporary(".met");
        english(() -> written(() -> SnapshotFile.write(run, inEnglish.toString())));
        spanish(() -> written(() -> SnapshotFile.write(run, inSpanish.toString())));

        assertEquals(Files.readString(inEnglish), Files.readString(inSpanish));
        final MetricsRun read = spanish(() -> SnapshotFile.read(inEnglish.toFile()).run());
        assertEquals(0.25, read.getResults(MetricLevel.CLASS).getValueForMetric(JAVADOCED, "p.Big"), 0.0);
    }

    public void testTheProjectBaselineIsTheSameAndIsReadInBothLanguages() {
        final Acceptances accepted = Acceptances.of(List.of(new Acceptance(JAVADOCED, "p.Big", 0.25, null)));
        final Element inEnglish = english(() -> BaselineXml.write(accepted));
        final Element inSpanish = spanish(() -> BaselineXml.write(accepted));

        assertEquals(JDOMUtil.write(inEnglish), JDOMUtil.write(inSpanish));
        assertTrue(JDOMUtil.write(inSpanish), JDOMUtil.write(inSpanish).contains(" value=\"0.25\""));
        assertEquals(accepted.all(), spanish(() -> BaselineXml.read(inEnglish, "test")).all());
    }

    public void testAProfileIsTheSameAndIsReadInBothLanguages() throws IOException {
        final MetricsProfile profile = SarifExporterTest.profile();
        final Path inEnglish = temporary(".metrics");
        final Path inSpanish = temporary(".metrics");
        english(() -> written(() -> ProfileTransfer.export(profile, inEnglish)));
        spanish(() -> written(() -> ProfileTransfer.export(profile, inSpanish)));

        assertEquals(Files.readString(inEnglish), Files.readString(inSpanish));
        final MetricsProfile read = spanish(() -> {
            try {
                return ProfileTransfer.read(inEnglish, MetricsProfileRepository.getInstance());
            } catch (ProfileTransfer.ImportException e) {
                throw new AssertionError(e);
            }
        });
        assertEquals(new ThresholdSetting.Custom(50),
                read.getMetricInstance(JAVADOCED).getThreshold(Side.BELOW, ThresholdLevel.WARNING));
    }

    private Path temporary(@NotNull String suffix) throws IOException {
        final Path file = Files.createTempFile("percentages", suffix);
        disposeOnTearDown(() -> written(() -> Files.deleteIfExists(file)));
        return file;
    }

    private interface Write {
        void run() throws IOException;
    }

    private static Void written(Write write) {
        try {
            write.run();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        return null;
    }
}
