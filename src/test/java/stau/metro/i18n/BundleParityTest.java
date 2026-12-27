package stau.metro.i18n;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.testutil.BundleFiles;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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
    private static final List<String> INSPECTION_DESCRIPTIONS = List.of("StauMetroThreshold.html",
            "StauMetroThreshold_es.html");

    // One name for each concept: what the English texts do not say, and why
    private static final List<Pattern> FORBIDDEN_IN_ENGLISH = List.of(
            // US spelling
            term("behaviour|colour|neighbour|favour|labelled|\\bcancelled\\b|\\bgrey|artefact|catalogue"),
            term("analys(e[ds]?|ing)\\b"),
            term("(recogn|special|organ|normal|penal|initial|summar)is(e|ing|ation)"),
            // a value is "beyond" a threshold, which can also be a minimum
            term("\\bexceed"),
            term("(over|above|past) the threshold"),
            // it is a "threshold"; the limits of a rule or of an approximation are another thing
            term("(warning|error|reference) limit|(over|beyond) the limit"),
            // "hot spots", "errors: 2" and "warnings: 3"
            term("elements? (with problems|in (error|warning))"),
            term("\\bin (error|warning): "),
            term("measurement settings"),
            term("(prebuilt|system|personal) profile"),
            // "production code"
            term("product code"));
    // What only the texts of the interface avoid: the help of a metric has computed properties and static analyzers
    private static final List<Pattern> FORBIDDEN_IN_THE_ENGLISH_INTERFACE = List.of(
            term("\\bcomput(e[ds]?|ing|ations?)\\b"),
            term("\\banalyz"),
            // a "threshold": the only limit of the interface is that of time
            term("(?<!\\btime )\\blimit"));
    private static final List<Pattern> FORBIDDEN_IN_SPANISH = List.of(
            term("archivo"),
            term("carpeta"),
            term("librer[ií]a"),
            Pattern.compile("\\bun API\\b"),
            // the settings page calls them "opciones de medición"
            term("ajustes? de medi"),
            // the texts say "tú"
            term("\\b(desactívela|introduzca|seleccione|pulse|elija|actualice|usted)\\b"),
            // a value "rebasa" a threshold or is "fuera de umbral"; "clase superior" is something else
            term("\\bsuper(a|an|ar|aron|ad[oa]s?|e|en)\\b|\\bsuperó(?!\\p{L})"),
            term("\\bexced"),
            // "puntos calientes", "errores: 2" and "avisos: 3"
            term("elementos? (con problemas|en (error|aviso))"),
            term("\\ben (error|aviso): "),
            term("predefinid|perfil(es)? del? sistema"),
            // "media"
            term("promedio"),
            // "código de producción" and "código de test"
            term("código de (producto|pruebas?)|clases? de pruebas?"),
            // "nivel superior"
            term("primer nivel"),
            // "sobrescribir"
            term("\\bredefin"),
            // "Envidia de características"
            term("envidia de funcionalidad"),
            // it is an "umbral"
            term("l[ií]mites? del? (aviso|error|referencia)"));
    private static final List<Pattern> FORBIDDEN_IN_THE_SPANISH_INTERFACE = List.of(
            // an "umbral": the only limit of the interface is that of time
            term("\\bl[ií]mite(?!( de tiempo|, en minutos))"));

    private static Pattern term(String regex) {
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static void assertAvoids(List<Pattern> forbidden, String place, String text) {
        for (Pattern term : forbidden) {
            final Matcher matcher = term.matcher(text);
            if (matcher.find()) {
                fail(place + " uses the forbidden term \"" + matcher.group() + "\": " + text);
            }
        }
    }

    private static void assertBundlesAvoid(List<Pattern> forbidden, List<String> bundles, String locale) {
        for (String bundle : bundles) {
            final Properties texts = BundleFiles.properties(bundle, locale);
            for (String key : keys(texts)) {
                assertAvoids(forbidden, bundle + ": " + key, texts.getProperty(key));
            }
        }
    }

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

    public void testEnglishBundlesAvoidForbiddenTerms() {
        assertBundlesAvoid(FORBIDDEN_IN_ENGLISH, BUNDLES, null);
        assertBundlesAvoid(FORBIDDEN_IN_THE_ENGLISH_INTERFACE, List.of("MetroBundle"), null);
    }

    public void testSpanishBundlesAvoidForbiddenTerms() {
        assertBundlesAvoid(FORBIDDEN_IN_SPANISH, BUNDLES, "es");
        assertBundlesAvoid(FORBIDDEN_IN_THE_SPANISH_INTERFACE, List.of("MetroBundle"), "es");
    }

    public void testTheInspectionDescriptionsAvoidForbiddenTerms() throws IOException {
        for (String name : INSPECTION_DESCRIPTIONS) {
            try (InputStream in = BundleParityTest.class.getResourceAsStream("/inspectionDescriptions/" + name)) {
                assertNotNull(name, in);
                final String text = new String(in.readAllBytes(), StandardCharsets.UTF_8).replaceAll("\\s+", " ");
                assertAvoids(name.endsWith("_es.html") ? FORBIDDEN_IN_SPANISH : FORBIDDEN_IN_ENGLISH, name, text);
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
        final Properties spanish = BundleFiles.properties("MetroBundle", "es");
        for (String key : List.of("settings.commits.note", "summary.priority.meaning")) {
            assertTrue(key, english.getProperty(key).contains("the excess multiplied by the commits"));
            assertTrue(key, spanish.getProperty(key).contains("el exceso multiplicado por los commits"));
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
            assertEquals("1 de 200 (0,5\u00A0%) suma el 50\u00A0% del total; 3 (1,5\u00A0%) suman el 80\u00A0%",
                    MetroBundle.message("charts.concentration.summary", "1", "200", NumberTexts.format(0.005, true),
                            "3", NumberTexts.format(0.015, true), 1, 3));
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

    // As NumberTexts writes those that it formats; what an English text writes together stays so
    public void testTheSpanishTextsOfTheInterfaceWriteAPercentageWithANoBreakSpace() {
        final Pattern percentage = Pattern.compile("([\\d}])([ \u00A0]?)%");
        for (String locale : new String[]{null, "es"}) {
            final Properties texts = BundleFiles.properties("MetroBundle", locale);
            for (String key : texts.stringPropertyNames()) {
                final Matcher matcher = percentage.matcher(texts.getProperty(key));
                while (matcher.find()) {
                    assertEquals(key, locale == null ? "" : "\u00A0", matcher.group(2));
                }
            }
        }
        assertEquals("Calculando: 10\u00A0%", StauLocale.withOverride(StauLocale.SPANISH,
                () -> MetroBundle.message("cli.progress.percent", 10)));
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
