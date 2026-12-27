package stau.metro.bench;

import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.openapi.application.ReadAction;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import stau.metro.breakdown.MetricBreakdown;
import stau.metro.core.Metric;
import stau.metro.testutil.MetricTestCase;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/// Checks that what adds up to a value adds up to it ([MetricBreakdown]) for every method and class of the corpus of the
/// benchmarks, some 2,000 files of three libraries of Java: [stau.metro.testutil.RecordingResultSink] compares the
/// parts with each value of the run. Excluded from the usual tests, as it is slow for what it adds to them. Run with
/// `./gradlew test -Pbenchmark=true --tests stau.metro.bench.BreakdownCorpusBenchmark`.
public class BreakdownCorpusBenchmark extends MetricTestCase {

    public void testThePartsAddUpInTheWholeCorpus() throws IOException {
        final String corpus = System.getProperty("stau.benchmark.corpus");
        assertNotNull("Run with ./gradlew test -Pbenchmark=true", corpus);
        final List<Path> sources;
        try (Stream<Path> walk = Files.walk(Path.of(corpus))) {
            sources = walk.filter(path -> path.toString().endsWith(".java")).sorted().toList();
        }
        assertTrue("files: " + sources.size(), sources.size() > 1000);
        for (final Metric metric : MetricBreakdown.METRICS) {
            int values = 0;
            for (final Path source : sources) {
                values += ReadAction.computeBlocking(() -> calculate(metric, List.of(read(source)))).size();
            }
            System.out.printf("%s: the parts add up in %d files, with %d names of methods or classes%n", metric.getId(), sources.size(), values);
            assertTrue(metric.getId() + ": " + values, values > 1000);
        }
    }

    private PsiFile read(Path source) {
        try {
            return PsiFileFactory.getInstance(getProject()).createFileFromText(source.getFileName().toString(),
                    JavaFileType.INSTANCE, Files.readString(source, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
