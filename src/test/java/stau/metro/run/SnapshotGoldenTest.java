package stau.metro.run;

import com.intellij.openapi.fileTypes.PlainTextFileType;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.testutil.GoldenFiles;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Pins the bytes of a snapshot to golden/snapshot.met, with the plugin version and the time stamp replaced (the time
 * stamp depends on the time zone), and checks that reading it back gives the same values.
 */
public class SnapshotGoldenTest extends BasePlatformTestCase {

    private static final String PROFILE = "a<b & \"c\"";
    private static final String METHOD = "m<T>(List<String>) 😀";

    private Metric metric(String id) {
        return CatalogTestSupport.builtInMetrics().stream()
                .filter(m -> m.getId().equals(id))
                .findFirst()
                .orElseThrow();
    }

    public void testSnapshotMatchesGoldenAndReadsBack() throws IOException {
        final Metric ratio = metric("class.comment-ratio");
        final Metric count = metric("method.cognitive-complexity");
        final Metric fileCount = metric("filetype.cloc");

        final MetricsRun run = new MetricsRun();
        run.setProfileName(PROFILE);
        run.setTimestamp(new TimeStamp("Fri, 13 Nov 2026 10:00:00 UTC"));
        run.getResults(MetricLevel.CLASS).postValue(ratio, "com.acme.A", 3, 5);
        run.getResults(MetricLevel.CLASS).postValue(ratio, "com.acme.B", 0, 0);
        run.getResults(MetricLevel.METHOD).postValue(count, METHOD, 4);
        run.getResults(MetricLevel.FILE_TYPE)
                .postValue(fileCount, PlainTextFileType.INSTANCE.getName(), 2);

        final File file = File.createTempFile("snapshot", ".met");
        try {
            SnapshotFile.write(run, file.getPath());
            final String text = Files.readString(file.toPath(), StandardCharsets.UTF_8)
                    .replaceFirst("timestamp=\"[^\"]*\"", "timestamp=\"@TIMESTAMP@\"")
                    .replaceFirst("version=\"[^\"]*\"", "version=\"@VERSION@\"");
            GoldenFiles.check("snapshot.met", text);

            final MetricsRun back = SnapshotFile.read(file).run();
            assertNotNull(back);
            assertEquals(PROFILE, back.getProfileName());
            assertEquals(run.getTimestamp().toString(), back.getTimestamp().toString());
            assertFraction(back, ratio, "com.acme.A", 3, 5);
            assertFraction(back, ratio, "com.acme.B", 0, 0);
            assertFraction(back, count, METHOD, 4, 1);
            assertFraction(back, fileCount, PlainTextFileType.INSTANCE.getName(), 2, 1);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    private static void assertFraction(MetricsRun run, Metric metric, String measured, double numerator,
                                       double denominator) {
        final MetricsResult.Fraction fraction = run.getResults(metric.getLevel())
                .getFractionForMetric(metric, measured);
        assertNotNull(metric.getId() + " " + measured, fraction);
        assertEquals(new MetricsResult.Fraction(numerator, denominator), fraction);
    }
}
