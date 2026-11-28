package stau.metro.metrics;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.core.Metric;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.dependency.DependencyMap;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Pins the metadata of every metric (id, level, type, dependents, names in both languages, calculator class)
 * to src/test/resources/metric-metadata-reference.txt. With -Dstau.metrics.reference.regenerate=true the file is
 * rewritten instead of compared.
 */
public class MetricMetadataReferenceTest extends BasePlatformTestCase {

    private static final String RESOURCE = "metric-metadata-reference.txt";
    private static final Path SOURCE = Path.of(System.getProperty("stau.metrics.reference.source",
            "src/test/resources/" + RESOURCE));

    public void testMatchesReference() throws IOException {
        final List<Metric> metrics = CatalogTestSupport.builtInMetrics().stream()
                .sorted(Comparator.comparing(Metric::getId))
                .toList();
        final StringBuilder actual = new StringBuilder();
        for (Metric metric : metrics) {
            actual.append(String.join("\t",
                    metric.getId(),
                    metric.getLevel().exportName(),
                    metric.getAggregation() + (metric.isRecursive() ? " recursive" : ""),
                    String.valueOf(metric.getInputs().contains(DependencyMap.INPUT)),
                    in(Locale.ENGLISH, metric, Metric::getDisplayName),
                    in(Locale.ENGLISH, metric, Metric::getAbbreviation),
                    in(StauLocale.SPANISH, metric, Metric::getDisplayName),
                    in(StauLocale.SPANISH, metric, Metric::getAbbreviation),
                    metric.createComputation().getClass().getSimpleName())).append('\n');
        }
        if (Boolean.getBoolean("stau.metrics.reference.regenerate")) {
            Files.writeString(SOURCE, actual.toString(), StandardCharsets.UTF_8);
            return;
        }
        try (InputStream in = getClass().getResourceAsStream("/" + RESOURCE)) {
            assertNotNull("Missing resource " + RESOURCE, in);
            assertEquals(new String(in.readAllBytes(), StandardCharsets.UTF_8), actual.toString());
        }
    }

    private static String in(Locale locale, Metric metric, Function<Metric, String> text) {
        return StauLocale.withOverride(locale, () -> text.apply(metric))
                .replace("\t", "\\t").replace("\n", "\\n");
    }
}
