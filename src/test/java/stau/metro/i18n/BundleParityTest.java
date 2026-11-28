package stau.metro.i18n;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.testutil.BundleFiles;

import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class BundleParityTest extends BasePlatformTestCase {

    private static final List<String> BUNDLES = List.of("MetroBundle", "MetricNamesBundle", "MetricHelpBundle");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\d+)[^}]*}");

    private static Set<String> keys(Properties properties) {
        return new TreeSet<>(properties.stringPropertyNames());
    }

    private static Set<String> placeholders(String text) {
        final Set<String> result = new TreeSet<>();
        final Matcher matcher = PLACEHOLDER.matcher(text);
        while (matcher.find()) {
            result.add(matcher.group(1));
        }
        return result;
    }

    public void testSpanishBundlesHaveTheSameKeysAsEnglish() {
        for (String bundle : BUNDLES) {
            final Set<String> english = keys(BundleFiles.properties(bundle, null));
            final Set<String> spanish = keys(BundleFiles.properties(bundle, "es"));
            final Set<String> onlyEnglish = new TreeSet<>(english);
            onlyEnglish.removeAll(spanish);
            final Set<String> onlySpanish = new TreeSet<>(spanish);
            onlySpanish.removeAll(english);
            assertEquals(bundle + ": keys without Spanish translation", Set.of(), onlyEnglish);
            assertEquals(bundle + ": Spanish keys missing in English", Set.of(), onlySpanish);
        }
    }

    public void testTranslationsKeepPlaceholders() {
        for (String bundle : BUNDLES) {
            final Properties english = BundleFiles.properties(bundle, null);
            final Properties spanish = BundleFiles.properties(bundle, "es");
            for (String key : english.stringPropertyNames()) {
                final String translation = spanish.getProperty(key);
                if (translation != null) {
                    assertEquals(bundle + ": placeholders of " + key,
                            placeholders(english.getProperty(key)), placeholders(translation));
                }
            }
        }
    }

    public void testAbbreviationsAreNotTranslated() {
        final Properties english = BundleFiles.properties("MetricNamesBundle", null);
        final Properties spanish = BundleFiles.properties("MetricNamesBundle", "es");
        for (String key : english.stringPropertyNames()) {
            if (key.endsWith(".abbreviation")) {
                assertEquals(key, english.getProperty(key), spanish.getProperty(key));
            }
        }
    }

    public void testAllBundlesFollowTheLanguageSwitch() {
        for (int round = 0; round < 2; round++) {
            StauLocale.withOverride(StauLocale.SPANISH, () -> {
                assertEquals("Todas las métricas", MetroBundle.message("ui.tree.root"));
                assertEquals("Complejidad ciclomática", MetricNamesBundle.message("method.cc.name"));
                assertEquals("Métricas de complejidad", MetricHelpBundle.message("profile.complexity.name"));
                return null;
            });
            StauLocale.withOverride(Locale.ENGLISH, () -> {
                assertEquals("All Metrics", MetroBundle.message("ui.tree.root"));
                assertEquals("Cyclomatic Complexity", MetricNamesBundle.message("method.cc.name"));
                assertEquals("Complexity metrics", MetricHelpBundle.message("profile.complexity.name"));
                return null;
            });
        }
    }
}
