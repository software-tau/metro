package stau.metro.run;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricsProfileRepository;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/// MTR-143: a snapshot is written and read as a stream, never whole in memory, and the evolution of a column reads
/// only that column, with the values of a full reading. The format stays the same both ways: a file written by an
/// earlier version reads the same and is written back byte for byte.
public class SnapshotFileStreamingTest extends BasePlatformTestCase {

    /// Written by version 0.1.4, which built the whole document before writing it and read it with JDOM
    private static final String WRITTEN_BY_0_1_4 = "/snapshots/written-by-0.1.4.met";

    private Path file;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        file = Files.createTempFile("snapshot", ".met");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            Files.deleteIfExists(file);
        } finally {
            super.tearDown();
        }
    }

    private static Metric registered(String id) {
        final Metric metric = MetricsProfileRepository.getInstance().getMetric(id);
        assertNotNull(id, metric);
        return metric;
    }

    private void copyFixture() throws IOException {
        try (InputStream in = getClass().getResourceAsStream(WRITTEN_BY_0_1_4)) {
            assertNotNull(in);
            Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static String withoutVersion(byte[] snapshot) {
        return new String(snapshot, StandardCharsets.UTF_8).replaceFirst("version=\"[^\"]*\"", "version=\"\"");
    }

    public void testASnapshotOfAnEarlierVersionIsReadAndWrittenBackTheSame() throws IOException {
        copyFixture();
        final byte[] written = Files.readAllBytes(file);

        final SnapshotReading reading = SnapshotFile.read(file.toFile());

        assertTrue(reading.isComplete());
        final MetricsRun run = reading.run();
        assertNotNull(run);
        assertEquals("Team <core> & \"friends\"", run.getProfileName());
        assertEquals("project:Team <core> & \"friends\"", run.getProfileKey());
        assertEquals("demo & co", run.getProjectName());
        assertEquals("Módulo 'app'\twithout\ntest sources", run.getScopeName());
        assertEquals("module:app\r\n-tests", run.getScopeKey());
        assertEquals(Set.of(registered("class.cbo"), registered("method.assert-statements")),
                run.getFailedMetrics());
        assertEquals(Set.of(registered("method.atfd")), run.getPartialMetrics());
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        final Metric cognitive = registered("method.cognitive-complexity");
        assertEquals(0.30000000000000004, methods.getValueForMetric(cognitive, "com.acme.B.ñandú(String) 😀"));
        assertEquals(1.0E10, methods.getValueForMetric(cognitive, "com.acme.C.\"quoted\"&amp;()"));
        assertEquals(2.5, methods.getValueForMetric(cognitive, "com.acme.C.line\nbreak()"));
        assertEquals(new MetricsResult.Fraction(4, 0),
                methods.getFractionForMetric(registered("method.comment-ratio"), "com.acme.B.ñandú(String) 😀"));
        assertEquals(31.0 / 9.0, run.getResults(MetricLevel.MODULE).getValueForMetric(registered("module.cc-avg"),
                "app"));

        SnapshotFile.write(run, file.toString());

        assertEquals(withoutVersion(written), withoutVersion(Files.readAllBytes(file)));
    }

    // Far more references to entities (the `<` of the generics, written `&lt;`) than the 100,000 the JDK allows by
    // default, and a ratio of nothing every third row
    public void testALargeSnapshotIsWrittenAndReadBackWhole() throws IOException {
        final MetricsRun run = largeRun();

        SnapshotFile.write(run, file.toString());
        final SnapshotReading reading = SnapshotFile.read(file.toFile());

        assertTrue(reading.isComplete());
        final MetricsRun read = reading.run();
        assertNotNull(read);
        final MetricsResult written = run.getResults(MetricLevel.METHOD);
        final MetricsResult back = read.getResults(MetricLevel.METHOD);
        assertEquals(Arrays.asList(written.getMeasuredObjects()), Arrays.asList(back.getMeasuredObjects()));
        assertEquals(Arrays.asList(written.getMetrics()), Arrays.asList(back.getMetrics()));
        for (Metric metric : written.getMetrics()) {
            for (String measured : written.getMeasuredObjects()) {
                assertEquals(metric.getId() + " " + measured, written.getFractionForMetric(metric, measured),
                        back.getFractionForMetric(metric, measured));
            }
        }
    }

    private static MetricsRun largeRun() {
        final Metric complexity = registered(MethodMetrics.CYCLOMATIC_COMPLEXITY.getId());
        final Metric lines = registered(MethodMetrics.LINES_OF_CODE.getId());
        final Metric depth = registered(MethodMetrics.NESTING_DEPTH.getId());
        final Metric comments = registered(MethodMetrics.COMMENT_RATIO.getId());
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp("Fri, 11 Dec 2026 09:15:00 UTC"));
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        for (int i = 0; i < 30_000; i++) {
            final String key = key(i);
            methods.postValue(complexity, key, 1 + i * 7919L % 37);
            methods.postValue(lines, key, i * 104729L % 1000 / 7.0);
            if (i % 11 != 0) {
                methods.postValue(depth, key, i % 6);
            }
            methods.postValue(comments, key, i % 5, i % 3);
        }
        return run;
    }

    // The key of the method of row i of the large run
    private static String key(int i) {
        return "p" + i % 50 + ".C" + i % 700 + ".m" + i + "(List<Map<K, V>>, String)" + (i % 1000 == 0 ? " \"&\n" : "");
    }

    public void testTheColumnOfASnapshotIsThatOfAFullReading() throws IOException {
        copyFixture();
        assertColumnsOfAFullReading(registered("method.cognitive-complexity"), "com.acme.C.line\nbreak()",
                "com.acme.B.ñandú(String) 😀");
        assertColumnsOfAFullReading(registered("method.atfd"), "com.acme.A.m()");
        assertColumnsOfAFullReading(registered("method.comment-ratio"), "com.acme.Z.z()", "com.acme.C.tab\there()");
        assertColumnsOfAFullReading(registered("class.comment-ratio"), "com.acme.B", "com.acme.C");
        assertColumnsOfAFullReading(registered("class.cognitive-avg"), "com.acme.A");
        assertColumnsOfAFullReading(registered("package.abstract-classes"), "");
        assertColumnsOfAFullReading(registered("project.ahf"), "demo & co");
        // in the file as failed, with no values
        assertColumnsOfAFullReading(registered("class.cbo"), "com.acme.A");

        SnapshotFile.write(largeRun(), file.toString());
        for (Metric metric : largeRun().getResults(MetricLevel.METHOD).getMetrics()) {
            assertColumnsOfAFullReading(metric, key(0), key(1), key(12_345), key(29_999));
        }
    }

    // The column read with each element, and with none, has the total, the mean and the value of a full reading
    private void assertColumnsOfAFullReading(Metric metric, String... elements) {
        final MetricsRun full = SnapshotFile.read(file.toFile()).run();
        assertNotNull(full);
        final MetricsResult results = full.getResults(metric.getLevel());
        final List<String> all = new ArrayList<>(Arrays.asList(elements));
        all.add("not.there()");
        all.add(null);
        for (String element : all) {
            final SnapshotFile.Column column = SnapshotFile.readColumn(file, metric, element);
            assertNotNull(column);
            final String what = metric.getId() + " " + element;
            assertEquals(what, full.getTimestamp().toString(), column.timestamp().toString());
            assertEquals(what, results.getTotalForMetric(metric), column.total());
            assertEquals(what, results.getAverageForMetric(metric), column.average());
            assertEquals(what, valueOf(results, metric, element), column.value());
        }
    }

    private static @Nullable Double valueOf(MetricsResult results, Metric metric, @Nullable String element) {
        return element == null ? null : results.getValueForMetric(metric, element);
    }

    // An element that may have more than one key, in a column in order and in one that is read again
    public void testTheColumnGivesTheValueOfTheFirstKeyItHas() throws IOException {
        final Metric lines = registered(MethodMetrics.LINES_OF_CODE.getId());
        for (List<String> order : List.of(List.of("a", "a [app]", "b"), List.of("b", "a", "a [app]"))) {
            final StringBuilder values = new StringBuilder();
            for (String element : order) {
                values.append("<VALUE measured=\"").append(element).append("\" numerator=\"").append(element.length())
                        .append("\" denominator=\"1\"/>\n");
            }
            Files.writeString(file, "<SNAPSHOT profile=\"p\" timestamp=\"" + new TimeStamp() + "\">\n"
                    + "<METRIC metric_id=\"" + lines.getId() + "\">\n" + values + "</METRIC>\n</SNAPSHOT>\n");

            assertEquals(1.0, SnapshotFile.readColumnOfAny(file, lines, List.of("a", "a [app]")).value());
            assertEquals(7.0, SnapshotFile.readColumnOfAny(file, lines, List.of("a [app]", "a")).value());
            assertEquals(7.0, SnapshotFile.readColumnOfAny(file, lines, List.of("a [lib]", "a [app]")).value());
            assertNull(SnapshotFile.readColumnOfAny(file, lines, List.of("a [lib]")).value());
            assertNull(SnapshotFile.readColumnOfAny(file, lines, List.of()).value());
        }
    }

    // No version writes them, but a full reading takes them: the last value of an element, in the place of its first
    public void testTheColumnOfValuesOutOfOrderOrRepeatedIsThatOfAFullReading() throws IOException {
        final Metric lines = registered(MethodMetrics.LINES_OF_CODE.getId());
        final Metric comments = registered(MethodMetrics.COMMENT_RATIO.getId());
        Files.writeString(file, "<SNAPSHOT profile=\"p\" timestamp=\"" + new TimeStamp() + "\">\n"
                + "<METRIC metric_id=\"" + lines.getId() + "\">\n"
                + "<VALUE measured=\"b\" numerator=\"0.1\" denominator=\"1\"/>\n"
                + "<VALUE measured=\"a\" numerator=\"0.2\" denominator=\"1\"/>\n"
                + "<VALUE measured=\"c\" numerator=\"1e16\" denominator=\"1\"/>\n"
                + "<VALUE measured=\"a\" numerator=\"0.3\" denominator=\"1\"/>\n"
                + "</METRIC>\n"
                + "<METRIC metric_id=\"" + comments.getId() + "\">\n"
                + "<VALUE measured=\"a\" numerator=\"1\" denominator=\"2\"/>\n"
                + "<VALUE measured=\"b\" numerator=\"3\" denominator=\"0\"/>\n"
                + "</METRIC>\n"
                + "<METRIC metric_id=\"" + comments.getId() + "\">\n"
                + "<VALUE measured=\"a\" numerator=\"5\" denominator=\"3\"/>\n"
                + "</METRIC>\n</SNAPSHOT>\n");

        assertColumnsOfAFullReading(lines, "a", "b", "c");
        assertColumnsOfAFullReading(comments, "a", "b");
    }

    // A package includes its subpackages: neither reading adds up its rows, whether they come in order or not, and the
    // value of a package is still read
    public void testTheColumnOfARecursiveMetricHasNoTotalNorAverage() throws IOException {
        final Metric lines = registered(PackageMetrics.LINES_OF_CODE_RECURSIVE.getId());
        final Metric comments = registered(PackageMetrics.COMMENT_RATIO_RECURSIVE.getId());
        for (List<String> packages : List.of(List.of("com", "com.acme"), List.of("com.acme", "com"))) {
            final StringBuilder xml = new StringBuilder("<SNAPSHOT profile=\"p\" timestamp=\"")
                    .append(new TimeStamp()).append("\">\n");
            for (Metric metric : List.of(lines, comments)) {
                xml.append("<METRIC metric_id=\"").append(metric.getId()).append("\">\n");
                for (String name : packages) {
                    xml.append("<VALUE measured=\"").append(name).append("\" numerator=\"30\" denominator=\"")
                            .append(metric.equals(lines) ? 1 : 60).append("\"/>\n");
                }
                xml.append("</METRIC>\n");
            }
            Files.writeString(file, xml.append("</SNAPSHOT>\n"));

            for (Metric metric : List.of(lines, comments)) {
                final SnapshotFile.Column column = SnapshotFile.readColumn(file, metric, "com");
                assertNotNull(column);
                assertNull(packages + " " + metric.getId(), column.total());
                assertNull(packages + " " + metric.getId(), column.average());
                assertEquals(metric.equals(lines) ? 30.0 : 0.5, column.value());
                assertColumnsOfAFullReading(metric, "com", "com.acme");
            }
        }
    }

    // The values of a run come in the order the code is traversed, and those of its snapshot in the order of the rows
    public void testTheAveragesOfARunAreThoseOfItsSnapshot() throws IOException {
        final Metric average = registered(ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY.getId());
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        final MetricsResult classes = run.getResults(MetricLevel.CLASS);
        classes.postValue(average, "C", 0.3);
        classes.postValue(average, "B", 0.2);
        classes.postValue(average, "A", 0.1);

        SnapshotFile.write(run, file.toString());

        final MetricsRun read = SnapshotFile.read(file.toFile()).run();
        assertNotNull(read);
        assertEquals(classes.getAverageForMetric(average),
                read.getResults(MetricLevel.CLASS).getAverageForMetric(average));
        final SnapshotFile.Column column = SnapshotFile.readColumn(file, average, null);
        assertNotNull(column);
        assertEquals(classes.getAverageForMetric(average), column.average());
    }

    public void testTheColumnLeavesOutTheMalformedValuesAsAFullReadingDoes() throws IOException {
        final Metric lines = registered(MethodMetrics.LINES_OF_CODE.getId());
        Files.writeString(file, "<SNAPSHOT profile=\"p\" timestamp=\"" + new TimeStamp() + "\">\n"
                + "<METRIC metric_id=\"" + lines.getId() + "\">\n"
                + "<VALUE measured=\"a\" numerator=\"3\" denominator=\"1\"/>\n"
                + "<VALUE measured=\"b\" numerator=\"x\" denominator=\"1\"/>\n"
                + "<VALUE measured=\"c\" numerator=\"4\"/>\n"
                + "<VALUE measured=\"d\" numerator=\"5\" denominator=\"1\"><EXTRA/></VALUE>\n"
                + "<OTHER><VALUE measured=\"e\" numerator=\"6\" denominator=\"1\"/></OTHER>\n"
                + "</METRIC>\n"
                + "<OTHER><METRIC metric_id=\"" + lines.getId() + "\">"
                + "<VALUE measured=\"f\" numerator=\"9\" denominator=\"1\"/></METRIC></OTHER>\n"
                + "</SNAPSHOT>\n");

        assertColumnsOfAFullReading(lines, "a", "b", "c", "d", "e", "f");
        final SnapshotFile.Column column = SnapshotFile.readColumn(file, lines, "d");
        assertNotNull(column);
        assertEquals(8.0, column.total());
        assertEquals(5.0, column.value());
        assertFalse("a value was dropped", column.whole());
    }

    // A total without the values of some files is not one to join with those that have them all
    public void testTheColumnSaysWhetherTheMetricHasAllItsValues() throws IOException {
        final Metric lines = registered(MethodMetrics.LINES_OF_CODE.getId());
        for (String root : List.of("", "<PARTIAL_METRIC metric_id=\"" + lines.getId() + "\"/>\n",
                "<FAILED_METRIC metric_id=\"" + lines.getId() + "\"/>\n")) {
            Files.writeString(file, "<SNAPSHOT profile=\"p\" timestamp=\"" + new TimeStamp() + "\">\n" + root
                    + "<METRIC metric_id=\"" + lines.getId() + "\">\n"
                    + "<VALUE measured=\"a\" numerator=\"3\" denominator=\"1\"/>\n"
                    + "</METRIC>\n</SNAPSHOT>\n");
            assertEquals(root, root.isEmpty(), SnapshotFile.readColumn(file, lines, null).whole());
        }
    }

    public void testNoColumnIsReadFromAFileThatGivesNoRun() throws IOException {
        final Metric lines = registered(MethodMetrics.LINES_OF_CODE.getId());
        for (String text : List.of("not a snapshot", "<SNAPSHOT profile=\"p\"/>",
                "<SNAPSHOT format=\"2\" profile=\"p\" timestamp=\"" + new TimeStamp() + "\"/>",
                "<SNAPSHOT profile=\"p\" timestamp=\"yesterday\"/>")) {
            Files.writeString(file, text);
            assertNull(text, SnapshotFile.read(file.toFile()).run());
            assertNull(text, SnapshotFile.readColumn(file, lines, null));
        }
    }

    // As when the whole document was loaded first: a file that ends too soon gives nothing, not the values before
    // its end, and is unreadable even if its root names a format of a later version
    public void testATruncatedSnapshotIsNotRead() throws IOException {
        SnapshotFile.write(largeRun(), file.toString());
        final byte[] whole = Files.readAllBytes(file);
        Files.write(file, Arrays.copyOf(whole, whole.length / 2));

        final SnapshotReading reading = SnapshotFile.read(file.toFile());

        assertEquals(SnapshotReading.Failure.UNREADABLE, reading.failure());
        assertNull(SnapshotFile.readColumn(file, registered(MethodMetrics.LINES_OF_CODE.getId()), null));

        Files.writeString(file, "<SNAPSHOT format=\"2\" profile=\"p\" timestamp=\"" + new TimeStamp()
                + "\"><METRIC metric_id=\"x\">");
        assertEquals(SnapshotReading.Failure.UNREADABLE, SnapshotFile.read(file.toFile()).failure());
    }

    // As an editor may save it
    public void testASnapshotThatStartsWithAByteOrderMarkIsRead() throws IOException {
        copyFixture();
        final byte[] written = Files.readAllBytes(file);
        final byte[] marked = new byte[written.length + 3];
        marked[0] = (byte) 0xEF;
        marked[1] = (byte) 0xBB;
        marked[2] = (byte) 0xBF;
        System.arraycopy(written, 0, marked, 3, written.length);
        Files.write(file, marked);

        final SnapshotReading reading = SnapshotFile.read(file.toFile());

        assertTrue(reading.isComplete());
        assertEquals("demo & co", reading.run().getProjectName());
    }

    // A key with half of a surrogate pair is written with a '?' in its place, as the whole document was encoded
    public void testACharThatIsNotUnicodeIsWrittenAsAQuestionMark() throws IOException {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD)
                .postValue(registered(MethodMetrics.LINES_OF_CODE.getId()), "a\uD800b\uDC00", 1);

        SnapshotFile.write(run, file.toString());

        assertTrue(Files.readString(file, StandardCharsets.UTF_8).contains("measured=\"a?b?\""));
    }

    // The document of a run with values of one metric, built whole and encoded at once, as version 0.1.4 wrote it
    private static byte[] writtenWhole(MetricsRun run, Metric metric) {
        final StringBuilder xml = new StringBuilder("<?xml version='1.0' encoding='UTF-8'?>\n<SNAPSHOT");
        attribute(xml, "format", String.valueOf(SnapshotFile.FORMAT));
        attribute(xml, "profile", run.getProfileName());
        attribute(xml, "timestamp", run.getTimestamp().toString());
        attribute(xml, "version", PluginVersion.get());
        xml.append(">\n  <METRIC");
        attribute(xml, "metric_id", metric.getId());
        xml.append(">\n");
        final MetricsResult results = run.getResults(metric.getLevel());
        for (String measured : results.getMeasuredObjects()) {
            final MetricsResult.Fraction fraction = results.getFractionForMetric(metric, measured);
            xml.append("    <VALUE");
            attribute(xml, "measured", measured);
            attribute(xml, "numerator", String.valueOf(fraction.numerator()));
            attribute(xml, "denominator", String.valueOf(fraction.denominator()));
            xml.append("/>\n");
        }
        xml.append("  </METRIC>\n</SNAPSHOT>");
        return xml.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void attribute(StringBuilder xml, String name, String value) {
        xml.append(' ').append(name).append("=\"").append(value.replace("&", "&amp;").replace("<", "&lt;")
                .replace("\"", "&quot;").replace("\n", "&#10;").replace("\r", "&#13;").replace("\t", "&#9;"))
                .append('"');
    }

    // The document is written in pieces of 64K chars, each encoded alone: one cut inside a surrogate pair would write
    // two '?' in place of the character. A key puts a pair across the first 64K, and every key has one
    public void testTheSnapshotWrittenInPiecesHasTheBytesOfTheWholeDocument() throws IOException {
        final Metric lines = registered(MethodMetrics.LINES_OF_CODE.getId());
        final MetricsRun run = piecesRun(lines, 0);
        final String whole = new String(writtenWhole(run, lines), StandardCharsets.UTF_8);
        final int emoji = whole.indexOf("n.across😀");
        assertTrue(emoji > 0 && emoji < (1 << 16));
        // padding the key before it moves the pair to straddle chars 65535 and 65536
        final MetricsRun padded = piecesRun(lines, (1 << 16) - 1 - (emoji + "n.across".length()));
        final byte[] expected = writtenWhole(padded, lines);
        assertEquals('\uD83D', new String(expected, StandardCharsets.UTF_8).charAt((1 << 16) - 1));
        assertTrue(expected.length > 3 << 16);

        SnapshotFile.write(padded, file.toString());

        assertTrue(Arrays.equals(expected, Files.readAllBytes(file)));
        final MetricsRun read = SnapshotFile.read(file.toFile()).run();
        assertNotNull(read);
        assertEquals(1.0, read.getResults(MetricLevel.METHOD).getValueForMetric(lines, "n.across😀"));
    }

    // Keys of about 40 chars, each with a surrogate pair: the one to cross the first 64K after a padded key, a lone
    // half of a pair, and enough keys after them for three more pieces
    private static MetricsRun piecesRun(Metric lines, int padding) {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp("Fri, 11 Dec 2026 09:15:00 UTC"));
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        for (int i = 0; i < 600; i++) {
            methods.postValue(lines, String.format("k%05d.Class.method(List<String>) 😀 ñ", i), i);
        }
        methods.postValue(lines, "m.pad" + "x".repeat(padding), 0);
        methods.postValue(lines, "n.across😀", 1);
        methods.postValue(lines, "o.lone\uD800half", 2);
        for (int i = 0; i < 2_500; i++) {
            methods.postValue(lines, String.format("q%05d.Class.method(List<String>) 😀 ñ", i), i);
        }
        return run;
    }

    // MTR-143: the JDK limits on the size of entities are lifted for the many `&lt;` of a large snapshot; that must
    // not open the reading to entities declared in the file, which a snapshot never has
    public void testAnEntityDeclaredInTheFileIsNotExpanded() throws IOException {
        Files.writeString(file, "<!DOCTYPE SNAPSHOT [<!ENTITY x \"EXPANDED\">]>\n"
                + "<SNAPSHOT profile=\"&x;\" timestamp=\"" + new TimeStamp() + "\"/>");

        assertEquals(SnapshotReading.Failure.UNREADABLE, SnapshotFile.read(file.toFile()).failure());
        assertNull(SnapshotFile.readColumn(file, registered(MethodMetrics.LINES_OF_CODE.getId()), null));
    }

    public void testEntitiesThatExpandBeyondMeasureAreRefusedAtOnce() throws IOException {
        final StringBuilder dtd = new StringBuilder("<!DOCTYPE SNAPSHOT [<!ENTITY lol0 \"lol\">");
        for (int i = 1; i <= 9; i++) {
            final String previous = "&lol" + (i - 1) + ";";
            dtd.append("<!ENTITY lol").append(i).append(" \"").append(previous.repeat(10)).append("\">");
        }
        Files.writeString(file, dtd + "]>\n<SNAPSHOT profile=\"&lol9;\" timestamp=\"" + new TimeStamp() + "\"/>");
        final long start = System.nanoTime();

        final SnapshotReading reading = SnapshotFile.read(file.toFile());

        assertEquals(SnapshotReading.Failure.UNREADABLE, reading.failure());
        assertNull(SnapshotFile.readColumn(file, registered(MethodMetrics.LINES_OF_CODE.getId()), null));
        // a billion "lol" would take far longer, if memory allowed it at all
        assertTrue(System.nanoTime() - start < 30_000_000_000L);
    }

    // A server of its own counts the connections: a reading that fetched the DTD would make one
    public void testAnExternalDtdIsNotFetched() throws Exception {
        final AtomicInteger connections = new AtomicInteger();
        try (ServerSocket server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
            final Thread accepting = new Thread(() -> {
                while (!server.isClosed()) {
                    try (Socket ignored = server.accept()) {
                        connections.incrementAndGet();
                    } catch (IOException e) {
                        return;
                    }
                }
            });
            accepting.start();
            Files.writeString(file, "<!DOCTYPE SNAPSHOT SYSTEM \"http://127.0.0.1:" + server.getLocalPort()
                    + "/x.dtd\">\n<SNAPSHOT profile=\"p\" timestamp=\"" + new TimeStamp() + "\"/>");

            final SnapshotReading reading = SnapshotFile.read(file.toFile());
            final SnapshotFile.Column column =
                    SnapshotFile.readColumn(file, registered(MethodMetrics.LINES_OF_CODE.getId()), null);

            server.close();
            accepting.join(10_000);
            assertEquals(0, connections.get());
            assertTrue(reading.isComplete());
            assertNotNull(column);
        }
    }
}
