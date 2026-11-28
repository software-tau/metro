package stau.metro.catalog;

import org.junit.Assert;
import stau.metro.core.Metric;
import stau.metro.core.MetricProvider;
import stau.metro.i18n.MetricHelpBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.DefaultMetricProvider;
import stau.metro.metrics.JavaMetricProvider;
import stau.metro.metrics.kotlin.KotlinMetricProvider;
import stau.metro.testutil.BundleFiles;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

public final class CatalogTestSupport {

    private static final int MAX_SUMMARY_LENGTH = 160;

    private CatalogTestSupport() {
    }

    /**
     * The bundled providers, instantiated directly so that Kotlin metrics are included even without the Kotlin plugin.
     */
    public static List<MetricProvider> builtInProviders() {
        return List.of(new DefaultMetricProvider(), new JavaMetricProvider(), new KotlinMetricProvider());
    }

    public static List<Metric> builtInMetrics() {
        final List<Metric> metrics = new ArrayList<>();
        for (MetricProvider provider : builtInProviders()) {
            metrics.addAll(provider.getMetrics());
        }
        return metrics;
    }

    /**
     * Each key must exist, not be blank and be shown verbatim, in English and in Spanish.
     */
    public static void assertTextsPresent(Collection<String> keys) {
        final Properties english = BundleFiles.properties("MetricHelpBundle", null);
        final Properties spanish = BundleFiles.properties("MetricHelpBundle", "es");
        final List<String> problems = new ArrayList<>();
        for (String key : keys) {
            check(problems, english, key, Locale.ENGLISH);
            check(problems, spanish, key, StauLocale.SPANISH);
        }
        Assert.assertTrue(String.join("\n", problems), problems.isEmpty());
    }

    public static void assertConceptTextsComplete(Set<QualityAspect> aspects) {
        final List<String> keys = new ArrayList<>();
        for (MetricConcept concept : MetricCatalog.getInstance().concepts()) {
            if (aspects.contains(concept.aspect())) {
                for (String field : MetricConcept.TEXT_FIELDS) {
                    keys.add(concept.textKey(field));
                }
            }
        }
        Assert.assertFalse("No concepts for " + aspects, keys.isEmpty());
        assertTextsPresent(keys);
    }

    private static void check(List<String> problems, Properties properties, String key, Locale locale) {
        final String raw = properties.getProperty(key);
        final String language = locale.getLanguage();
        if (raw == null || raw.isBlank()) {
            problems.add(language + ": missing " + key);
            return;
        }
        if (raw.contains("{") || raw.contains("}")) {
            problems.add(language + ": " + key + " must not contain braces");
        }
        if (key.endsWith(".summary") && raw.length() > MAX_SUMMARY_LENGTH) {
            problems.add(language + ": " + key + " is longer than " + MAX_SUMMARY_LENGTH + " characters");
        }
        final String shown = StauLocale.withOverride(locale, () -> MetricHelpBundle.find(key));
        if (!raw.equals(shown)) {
            problems.add(language + ": " + key + " is not shown verbatim: " + shown);
        }
    }
}
