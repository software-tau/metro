package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.util.JDOMUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jdom.Element;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfileRepository;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class SnapshotFileTest extends BasePlatformTestCase {

    private static File snapshotFile() throws IOException {
        final File file = Files.createTempFile("snapshot", ".met").toFile();
        file.deleteOnExit();
        return file;
    }

    /** The instance registered by the Java provider, which is the one a snapshot is read back into. */
    private static Metric registeredRatio() {
        final Metric metric =
                MetricsProfileRepository.getInstance().getMetric(ClassMetrics.PERCENT_METHODS_JAVADOCED.getId());
        assertNotNull(metric);
        return metric;
    }

    public void testSnapshotKeepsTheFractionsOfRatios() throws IOException {
        final Metric ratio = registeredRatio();
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        final MetricsResult results = run.getResults(MetricLevel.CLASS);
        results.postValue(ratio, "A", 3.0, 5.0);
        results.postValue(ratio, "B", 0.0, 1.0);
        results.postValue(ratio, "Marker", 0.0, 0.0);
        final File file = snapshotFile();

        SnapshotFile.write(run, file.getPath());
        final MetricsRun read = SnapshotFile.read(file);

        assertNotNull(read);
        final MetricsResult readResults = read.getResults(MetricLevel.CLASS);
        assertEquals(List.of("A", "B", "Marker"), List.of(readResults.getMeasuredObjects()));
        assertEquals(0.6, readResults.getValueForMetric(ratio, "A"));
        assertNull(readResults.getValueForMetric(ratio, "Marker"));
        // The ratio of the sums (3/6), not the mean of the ratios (0.3)
        assertEquals(0.5, readResults.getAverageForMetric(ratio));
    }

    public void testWritesMetricIdAttribute() throws Exception {
        final Metric ratio = registeredRatio();
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.CLASS).postValue(ratio, "A", 3.0, 5.0);
        final File file = snapshotFile();

        SnapshotFile.write(run, file.getPath());

        final Element element = JDOMUtil.load(file.toPath()).getChild("METRIC");
        assertEquals(ratio.getId(), element.getAttributeValue("metric_id"));
        assertNull(element.getAttributeValue("class_name"));
    }

    public void testIgnoresPreSpASnapshotEntries() throws IOException {
        final Metric ratio = registeredRatio();
        final File file = snapshotFile();
        Files.writeString(file.toPath(), "<SNAPSHOT profile=\"p\" timestamp=\"" + new TimeStamp()
                + "\" version=\"1\">\n"
                + "<METRIC class_name=\"stau.metro.stockmetrics.classMetrics.AverageOperationSizeMetric\">\n"
                + "<VALUE measured=\"A\" numerator=\"3.0\" denominator=\"5.0\"/>\n</METRIC>\n</SNAPSHOT>\n");

        final MetricsRun read = SnapshotFile.read(file);

        assertNotNull(read);
        assertNull(read.getResults(MetricLevel.CLASS).getValueForMetric(ratio, "A"));
    }

    public void testSnapshotCanBeWrittenAndReadBack() throws IOException {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("My profile");
        run.setTimestamp(new TimeStamp());
        final File file = Files.createTempFile("snapshot", ".met").toFile();
        file.deleteOnExit();

        SnapshotFile.write(run, file.getPath());

        final MetricsRun read = SnapshotFile.read(file);
        assertNotNull(read);
        assertEquals("My profile", read.getProfileName());
    }

    public void testSnapshotRecordsPluginVersion() throws Exception {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("My profile");
        run.setTimestamp(new TimeStamp());
        final File file = Files.createTempFile("snapshot", ".met").toFile();
        file.deleteOnExit();

        SnapshotFile.write(run, file.getPath());

        // build.gradle.kts passes the project version (e.g. 1.0-SNAPSHOT-262) to the tests
        assertEquals(System.getProperty("stau.plugin.version"),
                JDOMUtil.load(file.toPath()).getAttributeValue("version"));
    }

    // U8: a snapshot that cannot be written reports the failure so that the action can show it
    public void testWritingToADirectoryFails() throws IOException {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("My profile");
        run.setTimestamp(new TimeStamp());
        final File directory = Files.createTempDirectory("snapshot").toFile();
        directory.deleteOnExit();

        try {
            SnapshotFile.write(run, directory.getPath());
            fail("a directory cannot be written as a snapshot");
        } catch (IOException expected) {
            // shown to the user by CreateSnapshotAction
        }
    }

    public void testTimestampWrittenInOneLocaleIsReadInAnother() {
        final Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.of("es", "ES"));
            final String written = new TimeStamp().toString();
            Locale.setDefault(Locale.US);
            assertEquals(written, new TimeStamp(written).toString());
        } finally {
            Locale.setDefault(original);
        }
    }

    public void testBrokenSnapshotWithSupplementaryCharactersIsRepaired() throws IOException {
        final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        // An unescaped '<' breaks the XML; the emoji is a surrogate pair
        final String measured = "a.B.m(List<String>) 😀";
        final File file = Files.createTempFile("snapshot", ".met").toFile();
        file.deleteOnExit();
        Files.writeString(file.toPath(),
                "<SNAPSHOT profile=\"p\" timestamp=\"" + new TimeStamp() + "\" version=\"1\">\n"
                + "<METRIC metric_id=\"" + cc.getId() + "\">\n"
                + "<VALUE measured=\"" + measured + "\" numerator=\"3.0\" denominator=\"1.0\"/>\n"
                + "</METRIC>\n</SNAPSHOT>\n");

        final MetricsRun read = SnapshotFile.read(file);

        assertNotNull(read);
        assertEquals(List.of(measured),
                List.of(read.getResults(MetricLevel.METHOD).getMeasuredObjects()));
    }

    public void testTheCalculatedMetricsAreNotWrittenToSnapshots() throws IOException {
        final Metric ratio = registeredRatio();
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.CLASS).postValue(ratio, "A", 3.0, 5.0);
        run.setCalculatedMetrics(List.of(ratio));
        final File file = snapshotFile();

        SnapshotFile.write(run, file.getPath());
        final MetricsRun read = SnapshotFile.read(file);

        assertNotNull(read);
        assertNull(read.getCalculatedMetrics());
    }

    public void testAFailedWriteKeepsThePreviousSnapshot() throws IOException {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        // no time stamp: the write fails after the start of the document
        final File file = snapshotFile();
        Files.writeString(file.toPath(), "previous");

        try {
            SnapshotFile.write(run, file.getPath());
            fail("Expected the write to fail");
        } catch (NullPointerException expected) {
            // the failure itself
        }

        assertEquals("previous", Files.readString(file.toPath()));
    }

    public void testAFailedWriteKeepsTheOriginalIOException() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());

        try {
            SnapshotFile.write(run, new OutputStream() {
                @Override
                public void write(int b) throws IOException {
                    throw new IOException("disk full");
                }
            });
            fail("Expected an IOException");
        } catch (IOException e) {
            assertEquals("disk full", e.getMessage());
        }
    }

    public void testAMalformedValueDropsTheRestOfItsMetricOnly() throws IOException {
        final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricDefinition loc = MethodMetrics.LINES_OF_CODE;
        final File file = snapshotFile();
        Files.writeString(file.toPath(),
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!-- comment -->\n"
                + "<SNAPSHOT profile=\"p\" timestamp=\"" + new TimeStamp() + "\" version=\"1\">\n"
                + "<METRIC metric_id=\"" + cc.getId() + "\">\n"
                + "<VALUE measured=\"a.A.m()\" numerator=\"3.0\" denominator=\"1.0\"/>\n"
                + "<VALUE measured=\"a.A.n()\" numerator=\"x\" denominator=\"1.0\"/>\n"
                + "<VALUE measured=\"a.A.o()\" numerator=\"4.0\" denominator=\"1.0\"/>\n"
                + "</METRIC>\n"
                + "<OTHER><METRIC metric_id=\"" + loc.getId() + "\">"
                + "<VALUE measured=\"a.A.p()\" numerator=\"9.0\" denominator=\"1.0\"/></METRIC></OTHER>\n"
                + "<METRIC metric_id=\"" + loc.getId() + "\">\n"
                + "<VALUE measured=\"a.A.m()\" numerator=\"7.0\" denominator=\"1.0\"><EXTRA/></VALUE>\n"
                + "</METRIC>\n</SNAPSHOT>\n");

        final MetricsRun read = SnapshotFile.read(file);

        assertNotNull(read);
        final MetricsResult methods = read.getResults(MetricLevel.METHOD);
        assertEquals(List.of("a.A.m()"), List.of(methods.getMeasuredObjects()));
        assertEquals(3.0, methods.getValueForMetric(cc, "a.A.m()"));
        assertEquals(7.0, methods.getValueForMetric(loc, "a.A.m()"));
        assertEquals("p", read.getProfileName());
    }

    public void testASnapshotWithoutATimeStampOrNotXmlIsNotRead() throws IOException {
        final File file = snapshotFile();
        Files.writeString(file.toPath(), "<SNAPSHOT profile=\"p\"></SNAPSHOT>");
        assertNull(SnapshotFile.read(file));
        Files.writeString(file.toPath(), "not a snapshot");
        assertNull(SnapshotFile.read(file));
    }

    public void testASnapshotKeepsTheProjectAndTheScope() throws IOException {
        final AnalysisScope scope = new AnalysisScope(getProject());
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        run.setScope(scope);
        final File file = snapshotFile();

        SnapshotFile.write(run, file.getPath());
        final MetricsRun read = SnapshotFile.read(file);

        assertNotNull(read);
        assertEquals(getProject().getName(), read.getProjectName());
        assertEquals(scope.getDisplayName(), read.getScopeName());
        assertTrue(read.sameOriginAs(run));
    }

    public void testAnOldSnapshotHasNoProjectOrScope() throws IOException {
        final File file = snapshotFile();
        Files.writeString(file.toPath(),
                "<SNAPSHOT profile=\"p\" timestamp=\"" + new TimeStamp() + "\" version=\"1\">\n</SNAPSHOT>\n");

        final MetricsRun read = SnapshotFile.read(file);

        assertNotNull(read);
        assertNull(read.getProjectName());
        assertNull(read.getScopeName());
    }

    // R-01: a snapshot says which metrics failed or were partial in its run, so that a comparison with it can tell
    public void testASnapshotKeepsTheFailedAndThePartialMetrics() throws Exception {
        final Metric ratio = registeredRatio();
        final Metric cc = MetricsProfileRepository.getInstance().getMetric(MethodMetrics.CYCLOMATIC_COMPLEXITY.getId());
        final Metric loc = MetricsProfileRepository.getInstance().getMetric(MethodMetrics.LINES_OF_CODE.getId());
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.CLASS).postValue(ratio, "A", 3.0, 5.0);
        run.setFailedMetrics(List.of(cc));
        run.setPartialMetrics(List.of(ratio, loc));
        final File file = snapshotFile();

        SnapshotFile.write(run, file.getPath());
        final MetricsRun read = SnapshotFile.read(file);

        assertNotNull(read);
        assertEquals(Set.of(cc), read.getFailedMetrics());
        assertEquals(Set.of(ratio, loc), read.getPartialMetrics());
        final Element root = JDOMUtil.load(file.toPath());
        assertEquals(List.of(cc.getId()), root.getChildren("FAILED_METRIC").stream()
                .map(element -> element.getAttributeValue("metric_id")).toList());
        assertEquals(2, root.getChildren("PARTIAL_METRIC").size());
        assertEquals(1, root.getChildren("METRIC").size());
    }

    public void testASnapshotWithoutFailuresOrOfAnUnknownMetricHasNone() throws IOException {
        final File file = snapshotFile();
        Files.writeString(file.toPath(),
                "<SNAPSHOT profile=\"p\" timestamp=\"" + new TimeStamp() + "\" version=\"1\">\n"
                + "<FAILED_METRIC metric_id=\"no.such.Metric\"/>\n<PARTIAL_METRIC/>\n</SNAPSHOT>\n");

        final MetricsRun read = SnapshotFile.read(file);

        assertNotNull(read);
        assertEquals(Set.of(), read.getFailedMetrics());
        assertEquals(Set.of(), read.getPartialMetrics());
    }
}
