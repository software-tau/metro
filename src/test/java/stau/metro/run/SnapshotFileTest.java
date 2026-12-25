package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.util.JDOMUtil;
import com.intellij.psi.PsiDirectory;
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
import java.util.Map;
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
        final MetricsRun read = SnapshotFile.read(file).run();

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

        final MetricsRun read = SnapshotFile.read(file).run();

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

        final MetricsRun read = SnapshotFile.read(file).run();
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

        // build.gradle.kts passes the project version (e.g. 0.1.1) to the tests
        assertEquals(System.getProperty("stau.plugin.version"),
                JDOMUtil.load(file.toPath()).getAttributeValue("version"));
    }

    // The version is that of the values: a snapshot written again from one of another version keeps it, as a run of the
    // history that passes to another profile
    public void testTheVersionOfASnapshotIsReadAndKept() throws Exception {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("My profile");
        run.setTimestamp(new TimeStamp());
        final File file = Files.createTempFile("snapshot", ".met").toFile();
        file.deleteOnExit();
        SnapshotFile.write(run, file.getPath());
        final MetricsRun same = SnapshotFile.read(file).run();
        assertNotNull(same);
        assertFalse(run.hasOtherVersionThan(same));
        Files.writeString(file.toPath(), Files.readString(file.toPath())
                .replace("version=\"" + PluginVersion.get() + "\"", "version=\"0.0.1\""));

        final MetricsRun old = SnapshotFile.read(file).run();
        assertNotNull(old);
        assertEquals("0.0.1", old.getPluginVersion());
        assertTrue(run.hasOtherVersionThan(old));
        SnapshotFile.write(old.withMetrics(metric -> true), file.getPath());

        final MetricsRun header = SnapshotFile.readHeader(file.toPath());
        assertNotNull(header);
        assertEquals("0.0.1", header.getPluginVersion());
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

        final MetricsRun read = SnapshotFile.read(file).run();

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
        final MetricsRun read = SnapshotFile.read(file).run();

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

    // MTR-33: a malformed value is dropped alone, and its metric is told to be partial
    public void testAMalformedValueDropsOnlyThatValue() throws IOException {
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

        final SnapshotReading reading = SnapshotFile.read(file);

        final MetricsRun read = reading.run();
        assertNotNull(read);
        final MetricsResult methods = read.getResults(MetricLevel.METHOD);
        assertEquals(List.of("a.A.m()", "a.A.o()"), List.of(methods.getMeasuredObjects()));
        assertEquals(3.0, methods.getValueForMetric(cc, "a.A.m()"));
        assertEquals(4.0, methods.getValueForMetric(cc, "a.A.o()"));
        assertNull(methods.getValueForMetric(cc, "a.A.n()"));
        assertEquals(7.0, methods.getValueForMetric(loc, "a.A.m()"));
        assertEquals("p", read.getProfileName());
        assertEquals(Map.of(cc.getId(), 1), reading.discardedValues());
        assertEquals(1, reading.discardedValueCount());
        assertEquals(Set.of(registered(cc)), read.getPartialMetrics());
        assertFalse(reading.isComplete());
    }

    public void testAValueWithoutAnAttributeIsDroppedAlone() throws IOException {
        final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final File file = snapshotFile();
        Files.writeString(file.toPath(),
                "<SNAPSHOT profile=\"p\" timestamp=\"" + new TimeStamp() + "\">\n"
                + "<METRIC metric_id=\"" + cc.getId() + "\">\n"
                + "<VALUE measured=\"a.A.m()\" numerator=\"3.0\"/>\n"
                + "<VALUE numerator=\"3.0\" denominator=\"1.0\"/>\n"
                + "<VALUE measured=\"a.A.o()\" numerator=\"4.0\" denominator=\"1.0\"/>\n"
                + "</METRIC>\n</SNAPSHOT>\n");

        final SnapshotReading reading = SnapshotFile.read(file);

        assertNotNull(reading.run());
        assertEquals(List.of("a.A.o()"), List.of(reading.run().getResults(MetricLevel.METHOD).getMeasuredObjects()));
        assertEquals(Map.of(cc.getId(), 2), reading.discardedValues());
    }

    private static Metric registered(MetricDefinition definition) {
        final Metric metric = MetricsProfileRepository.getInstance().getMetric(definition.getId());
        assertNotNull(metric);
        return metric;
    }

    // MTR-33: what the file has and the installation does not know is reported, not dropped in silence
    public void testUnknownMetricsAreReported() throws IOException {
        final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final File file = snapshotFile();
        Files.writeString(file.toPath(),
                "<SNAPSHOT profile=\"p\" timestamp=\"" + new TimeStamp() + "\">\n"
                + "<FAILED_METRIC metric_id=\"kotlin.z\"/>\n"
                + "<PARTIAL_METRIC metric_id=\"kotlin.y\"/>\n"
                + "<METRIC metric_id=\"kotlin.b\"><VALUE measured=\"m\" numerator=\"1\" denominator=\"1\"/></METRIC>\n"
                + "<METRIC metric_id=\"kotlin.a\"/>\n"
                + "<METRIC metric_id=\"kotlin.b\"/>\n"
                + "<METRIC class_name=\"old.Metric\"/>\n"
                + "<METRIC metric_id=\"" + cc.getId() + "\">"
                + "<VALUE measured=\"a.A.m()\" numerator=\"3.0\" denominator=\"1.0\"/></METRIC>\n"
                + "</SNAPSHOT>\n");

        final SnapshotReading reading = SnapshotFile.read(file);

        assertEquals(List.of("kotlin.a", "kotlin.b", "kotlin.y", "kotlin.z"), reading.unknownMetrics());
        assertEquals(1, reading.unidentifiedMetrics());
        assertEquals(Map.of(), reading.discardedValues());
        assertFalse(reading.isComplete());
        assertTrue(reading.isRead());
        assertEquals(3.0, reading.run().getResults(MetricLevel.METHOD).getValueForMetric(cc, "a.A.m()"));
    }

    public void testASnapshotReadWithoutLossesIsComplete() throws IOException {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.CLASS).postValue(registeredRatio(), "A", 3.0, 5.0);
        final File file = snapshotFile();

        SnapshotFile.write(run, file.getPath());
        final SnapshotReading reading = SnapshotFile.read(file);

        assertTrue(reading.isComplete());
        assertNull(reading.failure());
    }

    // MTR-33: the root element has the format, so that a later change of the file can be told
    public void testASnapshotIsWrittenWithItsFormat() throws Exception {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        final File file = snapshotFile();

        SnapshotFile.write(run, file.getPath());

        assertEquals("1", JDOMUtil.load(file.toPath()).getAttributeValue("format"));
        assertEquals(1, SnapshotFile.FORMAT);
    }

    public void testASnapshotWithoutFormatIsOfFormat1() throws IOException {
        final File file = snapshotFile();
        Files.writeString(file.toPath(), "<SNAPSHOT profile=\"p\" timestamp=\"" + new TimeStamp() + "\"/>");

        assertTrue(SnapshotFile.read(file).isComplete());
    }

    public void testASnapshotOfAFutureFormatIsRejected() throws IOException {
        final File file = snapshotFile();
        Files.writeString(file.toPath(), "<SNAPSHOT format=\"2\" profile=\"p\" timestamp=\"" + new TimeStamp()
                + "\"><METRIC metric_id=\"" + MethodMetrics.CYCLOMATIC_COMPLEXITY.getId() + "\"/></SNAPSHOT>");

        final SnapshotReading reading = SnapshotFile.read(file);

        assertNull(reading.run());
        assertFalse(reading.isRead());
        assertEquals(SnapshotReading.Failure.UNSUPPORTED_FORMAT, reading.failure());
        assertEquals("2", reading.format());
    }

    public void testAFormatThatIsNotAPositiveIntegerIsRejected() throws IOException {
        final File file = snapshotFile();
        for (String format : List.of("abc", "0", "-1", "1.5", "")) {
            Files.writeString(file.toPath(), "<SNAPSHOT format=\"" + format + "\" profile=\"p\" timestamp=\""
                    + new TimeStamp() + "\"/>");
            final SnapshotReading reading = SnapshotFile.read(file);
            assertEquals(format, SnapshotReading.Failure.UNSUPPORTED_FORMAT, reading.failure());
            assertEquals(format, reading.format());
        }
    }

    public void testAFileThatIsNotASnapshotIsUnreadable() throws IOException {
        final File file = snapshotFile();
        Files.writeString(file.toPath(), "not a snapshot");

        final SnapshotReading reading = SnapshotFile.read(file);

        assertEquals(SnapshotReading.Failure.UNREADABLE, reading.failure());
        assertNull(reading.format());
    }

    // MTR-33: a metric that was partial in its run stays partial in the snapshot, with nothing lost in the reading
    public void testAPartialRunStaysPartialInTheSnapshot() throws IOException {
        final Metric ratio = registeredRatio();
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.CLASS).postValue(ratio, "A", 3.0, 5.0);
        run.setPartialMetrics(List.of(ratio));
        final File file = snapshotFile();

        SnapshotFile.write(run, file.getPath());
        final SnapshotReading reading = SnapshotFile.read(file);

        assertEquals(Set.of(ratio), reading.run().getPartialMetrics());
        assertTrue(reading.isComplete());
    }

    public void testASnapshotWithoutATimeStampOrNotXmlIsNotRead() throws IOException {
        final File file = snapshotFile();
        Files.writeString(file.toPath(), "<SNAPSHOT profile=\"p\"></SNAPSHOT>");
        assertNull(SnapshotFile.read(file).run());
        Files.writeString(file.toPath(), "not a snapshot");
        assertNull(SnapshotFile.read(file).run());
    }

    public void testASnapshotKeepsTheProjectAndTheScope() throws IOException {
        final AnalysisScope scope = new AnalysisScope(getProject());
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        run.setScope(scope);
        final File file = snapshotFile();

        SnapshotFile.write(run, file.getPath());
        final MetricsRun read = SnapshotFile.read(file).run();

        assertNotNull(read);
        assertEquals(getProject().getName(), read.getProjectName());
        assertEquals(scope.getDisplayName(), read.getScopeName());
        assertTrue(read.sameOriginAs(run));
    }

    // MTR-36: the name of the scope is for showing, the key is what a comparison goes by
    public void testASnapshotKeepsTheScopeKeyAndTheDisplayedName() throws IOException {
        final PsiDirectory directory = myFixture.addFileToProject("m1/src/A.java", "class A { }")
                .getContainingDirectory();
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        run.setScope(new AnalysisScope(directory) {
            @Override
            public String getDisplayName() {
                return "Directory 'm1/src'";
            }
        });
        final File file = snapshotFile();

        SnapshotFile.write(run, file.getPath());
        final MetricsRun read = SnapshotFile.read(file).run();

        assertNotNull(read);
        assertNotNull(run.getScopeKey());
        assertEquals(run.getScopeKey(), read.getScopeKey());
        assertEquals("Directory 'm1/src'", read.getScopeName());
        assertTrue(Files.readString(file.toPath()).contains("scope_key=\"" + run.getScopeKey() + "\""));
    }

    // MTR-36: a snapshot saved with the IDE in English, compared with a run of the same scope with the IDE in Spanish
    public void testASnapshotOfTheSameScopeInAnotherLanguageHasTheSameOrigin() throws IOException {
        final PsiDirectory directory = myFixture.addFileToProject("m1/src/A.java", "class A { }")
                .getContainingDirectory();
        final MetricsRun saved = new MetricsRun();
        saved.setProfileName("p");
        saved.setTimestamp(new TimeStamp());
        saved.setScope(new AnalysisScope(directory) {
            @Override
            public String getDisplayName() {
                return "Directory 'm1/src'";
            }
        });
        final MetricsRun current = new MetricsRun();
        current.setScope(new AnalysisScope(directory) {
            @Override
            public String getDisplayName() {
                return "Directorio 'm1/src'";
            }
        });
        final File file = snapshotFile();

        SnapshotFile.write(saved, file.getPath());
        final MetricsRun read = SnapshotFile.read(file).run();

        assertNotNull(read);
        assertTrue(current.sameOriginAs(read));
        assertTrue(read.sameOriginAs(current));
    }

    // MTR-36: a snapshot of before the key has only the name, and is compared by it as it was
    public void testASnapshotWithoutAScopeKeyIsComparedByTheName() throws IOException {
        final AnalysisScope scope = new AnalysisScope(getProject());
        final MetricsRun current = new MetricsRun();
        current.setScope(scope);
        final File file = snapshotFile();
        final String timestamp = new TimeStamp().toString();

        Files.writeString(file.toPath(), "<SNAPSHOT format=\"1\" profile=\"p\" timestamp=\"" + timestamp
                + "\" version=\"1\" project=\"" + getProject().getName() + "\" scope=\"" + scope.getDisplayName()
                + "\">\n</SNAPSHOT>\n");
        final MetricsRun same = SnapshotFile.read(file).run();
        Files.writeString(file.toPath(), "<SNAPSHOT format=\"1\" profile=\"p\" timestamp=\"" + timestamp
                + "\" version=\"1\" project=\"" + getProject().getName() + "\" scope=\"Directorio 'x'\">\n"
                + "</SNAPSHOT>\n");
        final MetricsRun other = SnapshotFile.read(file).run();

        assertNotNull(same);
        assertNotNull(other);
        assertNull(same.getScopeKey());
        assertTrue(current.sameOriginAs(same));
        assertFalse(current.sameOriginAs(other));
    }

    public void testAnOldSnapshotHasNoProjectOrScope() throws IOException {
        final File file = snapshotFile();
        Files.writeString(file.toPath(),
                "<SNAPSHOT profile=\"p\" timestamp=\"" + new TimeStamp() + "\" version=\"1\">\n</SNAPSHOT>\n");

        final MetricsRun read = SnapshotFile.read(file).run();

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
        final MetricsRun read = SnapshotFile.read(file).run();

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

        final MetricsRun read = SnapshotFile.read(file).run();

        assertNotNull(read);
        assertEquals(Set.of(), read.getFailedMetrics());
        assertEquals(Set.of(), read.getPartialMetrics());
    }

    // MTR-82: the key of the profile, which does not follow the language of the plugin, is kept beside its name
    public void testASnapshotKeepsTheKeyOfItsProfile() throws Exception {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("Revisión rápida");
        run.setProfileKey("builtin:quick-health-check");
        run.setTimestamp(new TimeStamp());
        final File file = snapshotFile();

        SnapshotFile.write(run, file.getPath());

        assertEquals("builtin:quick-health-check", JDOMUtil.load(file.toPath()).getAttributeValue("profile_key"));
        final MetricsRun read = SnapshotFile.read(file).run();
        assertNotNull(read);
        assertEquals("builtin:quick-health-check", read.getProfileKey());
        assertEquals("Revisión rápida", read.getProfileName());
    }

    public void testASnapshotWithoutAProfileKeyHasNone() throws IOException {
        final File file = snapshotFile();
        Files.writeString(file.toPath(), "<SNAPSHOT profile=\"p\" timestamp=\"" + new TimeStamp() + "\"/>");

        final MetricsRun read = SnapshotFile.read(file).run();

        assertNotNull(read);
        assertNull(read.getProfileKey());
        final MetricsRun header = SnapshotFile.readHeader(file.toPath());
        assertNotNull(header);
        assertNull(header.getProfileKey());
        assertEquals("p", header.getProfileName());
    }

    // The header is the root element only: the values are not read, and a broken value does not matter
    public void testTheHeaderOfASnapshotHasItsOriginAndNoValues() throws IOException {
        final File file = snapshotFile();
        final TimeStamp timestamp = new TimeStamp();
        Files.writeString(file.toPath(), "<?xml version='1.0' encoding='UTF-8'?>\n<SNAPSHOT format=\"1\" "
                + "profile=\"a&lt;b\" profile_key=\"user:a&lt;b\" timestamp=\"" + timestamp + "\" project=\"demo\" "
                + "scope=\"Module 'app'\" scope_key=\"module:app\">\n  <METRIC metric_id=\""
                + MethodMetrics.CYCLOMATIC_COMPLEXITY.getId() + "\">\n    <VALUE measured=\"A.m(List<String>)\" "
                + "numerator=\"1\" denominator=\"1\"/>\n  </METRIC>\n</SNAPSHOT>");

        final MetricsRun header = SnapshotFile.readHeader(file.toPath());

        assertNotNull(header);
        assertEquals("a<b", header.getProfileName());
        assertEquals("user:a<b", header.getProfileKey());
        assertEquals(timestamp.toString(), header.getTimestamp().toString());
        assertEquals("demo", header.getProjectName());
        assertEquals("Module 'app'", header.getScopeName());
        assertEquals("module:app", header.getScopeKey());
        assertFalse(header.hasResults());
    }

    public void testNoHeaderIsReadFromWhatIsNotASnapshotOfAKnownFormat() throws IOException {
        final File file = snapshotFile();
        for (String text : List.of("not a snapshot", "<OTHER timestamp=\"" + new TimeStamp() + "\"/>",
                "<SNAPSHOT format=\"2\" profile=\"p\" timestamp=\"" + new TimeStamp() + "\"/>",
                "<SNAPSHOT profile=\"p\"/>", "<SNAPSHOT profile=\"p\" timestamp=\"yesterday\"/>", "")) {
            Files.writeString(file.toPath(), text);
            assertNull(text, SnapshotFile.readHeader(file.toPath()));
        }
        assertNull(SnapshotFile.readHeader(file.toPath().resolveSibling("missing.met")));
    }
}
