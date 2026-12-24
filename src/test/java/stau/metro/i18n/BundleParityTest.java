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

    public void testSpanishBundlesAvoidForbiddenTerms() {
        final List<Pattern> forbidden = List.of(
                Pattern.compile("archivo", Pattern.CASE_INSENSITIVE),
                Pattern.compile("librer[ií]a", Pattern.CASE_INSENSITIVE),
                Pattern.compile("\\bun API\\b"),
                // the settings page calls them "opciones de medición"
                Pattern.compile("ajustes? de medi", Pattern.CASE_INSENSITIVE),
                // the texts say "tú"
                Pattern.compile("\\bdesactívela\\b", Pattern.CASE_INSENSITIVE));
        for (String bundle : BUNDLES) {
            final Properties spanish = BundleFiles.properties(bundle, "es");
            for (String key : spanish.stringPropertyNames()) {
                for (Pattern term : forbidden) {
                    assertFalse(bundle + ": " + key + " uses forbidden term " + term.pattern(),
                            term.matcher(spanish.getProperty(key)).find());
                }
            }
        }
    }

    // The scope of a run is its "ámbito"; "alcance" is only how far something reaches, as in "the reach of a change"
    public void testTheSpanishBundlesCallTheScopeAmbito() {
        final Pattern scope = Pattern.compile("\\bscope\\b", Pattern.CASE_INSENSITIVE);
        final Pattern reach = Pattern.compile("\\balcance", Pattern.CASE_INSENSITIVE);
        for (String bundle : BUNDLES) {
            final Properties english = BundleFiles.properties(bundle, null);
            final Properties spanish = BundleFiles.properties(bundle, "es");
            for (String key : english.stringPropertyNames()) {
                if (scope.matcher(english.getProperty(key)).find()) {
                    assertFalse(bundle + ": " + key + " calls the scope \"alcance\": " + spanish.getProperty(key),
                            reach.matcher(spanish.getProperty(key)).find());
                }
            }
        }
    }

    // "The excess by the commits" would read as the excess that the commits cause
    public void testThePriorityIsTheExcessMultipliedByTheCommits() {
        final Properties english = BundleFiles.properties("MetroBundle", null);
        for (String key : List.of("settings.commits.note", "summary.priority.meaning")) {
            assertTrue(key, english.getProperty(key).contains("the excess multiplied by the commits"));
        }
    }

    // UTF-8 read again as Latin-1 turns "é" into "Ã©" and "«" into "Â«"; neither "Ã" nor "Â" is a Spanish letter
    public void testBundlesHaveNoDoubleEncodedText() {
        final Pattern doubleEncoded = Pattern.compile("[ÃÂ][\\u0080-\\u00BF]");
        for (String bundle : BUNDLES) {
            for (String locale : new String[]{null, "es"}) {
                final Properties properties = BundleFiles.properties(bundle, locale);
                for (String key : properties.stringPropertyNames()) {
                    assertFalse(bundle + ": " + key + " has double-encoded text: " + properties.getProperty(key),
                            doubleEncoded.matcher(properties.getProperty(key)).find());
                }
            }
        }
    }

    public void testConcentrationSummaryUsesSingularForOneElement() {
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            assertEquals("1 de 200 (0,5%) suma el 50% del total; 3 (1,5%) suman el 80%",
                    MetroBundle.message("charts.concentration.summary", "1", "200", "0,5%", "3", "1,5%", 1, 3));
            return null;
        });
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("1 of 200 (0.5%) adds up to 50% of the total; 1 (0.5%) adds up to 80%",
                    MetroBundle.message("charts.concentration.summary", "1", "200", "0.5%", "1", "0.5%", 1, 1));
            assertEquals("2 of 200 (1%) add up to 50% of the total; 5 (2.5%) add up to 80%",
                    MetroBundle.message("charts.concentration.summary", "2", "200", "1%", "5", "2.5%", 2, 5));
            return null;
        });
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
