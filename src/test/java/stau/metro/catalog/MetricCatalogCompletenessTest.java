package stau.metro.catalog;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.core.MetricProvider;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.i18n.MetricHelpBundle;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.run.MetricsResult;
import stau.metro.testutil.BundleFiles;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

public class MetricCatalogCompletenessTest extends BasePlatformTestCase {

    private static final Map<String, Thresholds> DOCUMENTED_THRESHOLDS = Map.ofEntries(
            Map.entry("method.cc", Thresholds.of(10, 20)),
            Map.entry("method.cognitive-complexity", Thresholds.of(15, 25)),
            Map.entry("class.wmc", Thresholds.of(31, 47)),
            Map.entry("class.ocavg", Thresholds.of(3.1, 4.7)),
            // plugin defaults, with no published reference: the limits of method.cognitive-complexity for the
            // highest value, and about ten methods of average 4 and 8 for the total
            Map.entry("class.cognitive-max", Thresholds.of(15, 25)),
            Map.entry("class.cognitive-avg", Thresholds.of(4, 8)),
            Map.entry("class.cognitive-total", Thresholds.of(40, 80)),
            Map.entry("method.nbd", Thresholds.of(3, 5)),
            Map.entry("class.dit", Thresholds.of(5, 8)),
            Map.entry("class.cbo", Thresholds.of(13, 20)),
            Map.entry("class.rfc", Thresholds.of(50, 100)),
            Map.entry("method.ncloc", Thresholds.of(30, 100)),
            Map.entry("method.parameters", Thresholds.of(5, 7)),
            // SP2 thresholds
            Map.entry("package.cyclic-dependencies", Thresholds.errorOnly(0)),
            Map.entry("class.lcom", Thresholds.warnOnly(1)),
            Map.entry("package.d", Thresholds.warnOnly(0.7)),
            // Lanza and Marinescu: ATFD above FEW (5), WOC below a third
            Map.entry("class.atfd", Thresholds.warnOnly(5)),
            Map.entry("class.woc", Thresholds.warnOnly(0.33)),
            // Lanza and Marinescu's "one third" of TCC in the detection of God Classes
            Map.entry("class.tcc", Thresholds.warnOnly(0.33)),
            // Lanza and Marinescu: CINT and NOAV above the short memory capacity (7), LAA below a third
            Map.entry("method.cint", Thresholds.warnOnly(7)),
            Map.entry("method.noav", Thresholds.warnOnly(7)),
            Map.entry("method.laa", Thresholds.warnOnly(0.33)),
            // maintainability index: the bands of Visual Studio (below 20 and below 10)
            Map.entry("method.mi", Thresholds.of(20, 10)),
            Map.entry("class.mi-avg", Thresholds.of(20, 10)),
            Map.entry("class.mi-min", Thresholds.of(20, 10)),
            // NPath: Nejmeh's 200, and 1000 for action
            Map.entry("method.npath", Thresholds.of(200, 1000)),
            Map.entry("class.npath-max", Thresholds.of(200, 1000)),
            // Kotlin idioms, this project's convention
            Map.entry("method.not-null-assertions", Thresholds.of(1, 3)),
            Map.entry("class.not-null-assertion-density", Thresholds.of(0.02, 0.05)),
            // Kotlin coroutine risks: every use deserves a look
            Map.entry("method.global-scope-uses", Thresholds.warnOnly(0)),
            Map.entry("class.global-scope-uses", Thresholds.warnOnly(0)),
            Map.entry("method.run-blocking-calls", Thresholds.warnOnly(0)),
            Map.entry("class.run-blocking-calls", Thresholds.warnOnly(0)),
            Map.entry("method.async-without-await", Thresholds.warnOnly(0)),
            Map.entry("class.async-without-await", Thresholds.warnOnly(0)),
            // design smells: three type tests make a manual dispatch; static analysers report every empty catch,
            // lost cause and mutable static field
            Map.entry("method.type-dispatch", Thresholds.warnOnly(2)),
            Map.entry("method.empty-catches", Thresholds.warnOnly(0)),
            Map.entry("method.rethrows-without-cause", Thresholds.warnOnly(0)),
            Map.entry("class.mutable-static-fields", Thresholds.warnOnly(0)),
            // Kotlin design idioms: the Kotlin coding conventions, a bag of public state, Shotgun Surgery (Lanza and
            // Marinescu)
            Map.entry("method.nested-implicit-it", Thresholds.warnOnly(0)),
            Map.entry("class.public-mutable-state", Thresholds.warnOnly(2)),
            Map.entry("class.when-over-type", Thresholds.warnOnly(7)),
            Map.entry("interface.when-over-type", Thresholds.warnOnly(7)));

    private static final Set<String> ESSENTIAL_METRICS = Set.of(
            "method.ncloc", "method.cc", "method.cognitive-complexity", "class.wmc",
            "method.nbd", "method.parameters", "class.cbo", "class.lcom",
            "class.dit", "class.rfc", "class.javadoc-method-coverage", "project.test-ratio",
            "package.d", "package.cyclic-dependencies", "method.mi");

    private final MetricCatalog catalog = MetricCatalog.getInstance();

    public void testEveryBuiltInMetricBelongsToExactlyOneConcept() {
        final Set<String> registered = CatalogTestSupport.builtInMetrics().stream()
                .map(Metric::getId)
                .collect(Collectors.toCollection(TreeSet::new));
        final Set<String> catalogued = catalog.concepts().stream()
                .flatMap(concept -> concept.metricIds().stream())
                .collect(Collectors.toCollection(TreeSet::new));
        final Set<String> missing = new TreeSet<>(registered);
        missing.removeAll(catalogued);
        final Set<String> orphans = new TreeSet<>(catalogued);
        orphans.removeAll(registered);
        assertTrue("Not in catalog: " + missing, missing.isEmpty());
        assertTrue("In catalog but not registered: " + orphans, orphans.isEmpty());
    }

    public void testThresholdsAgreeWithDirection() {
        final List<String> problems = new ArrayList<>();
        for (MetricConcept concept : catalog.concepts()) {
            for (Map.Entry<String, Thresholds> entry : concept.thresholds().entrySet()) {
                final Thresholds thresholds = entry.getValue();
                final boolean bothLevels = thresholds.warn() != null && thresholds.error() != null;
                final boolean ok = switch (concept.direction()) {
                    case NEUTRAL -> false;
                    case HIGHER_IS_WORSE -> !bothLevels || thresholds.warn() < thresholds.error();
                    case HIGHER_IS_BETTER -> !bothLevels || thresholds.warn() > thresholds.error();
                };
                if (!ok) {
                    problems.add(entry.getKey() + " (" + concept.direction() + "): " + thresholds);
                }
            }
        }
        assertTrue(String.join("\n", problems), problems.isEmpty());
    }

    public void testRatioThresholdsAreFractions() {
        final Map<String, Metric> byId = new HashMap<>();
        CatalogTestSupport.builtInMetrics().forEach(metric -> byId.put(metric.getId(), metric));
        for (MetricConcept concept : catalog.concepts()) {
            for (Map.Entry<String, Thresholds> entry : concept.thresholds().entrySet()) {
                if (byId.get(entry.getKey()).getAggregation() == Aggregation.RATIO) {
                    final Thresholds t = entry.getValue();
                    for (Double value : Arrays.asList(t.warn(), t.error())) {
                        assertTrue(entry.getKey() + " thresholds must be fractions: " + t,
                                value == null || value >= 0 && value <= 1);
                    }
                }
            }
        }
    }

    public void testThresholdsMatchTheDocumentedValues() {
        final Map<String, Thresholds> actual = new TreeMap<>();
        catalog.concepts().forEach(concept -> actual.putAll(concept.thresholds()));
        assertEquals(new TreeMap<>(DOCUMENTED_THRESHOLDS), actual);
    }

    // "Above 10, ... Above 20, ...", or "Below 33%, ..." for a metric that is better the higher it is: a threshold that
    // changes in the catalog changes in both texts too
    public void testTheTextsSayEveryThresholdOfTheCatalog() {
        final List<String> missing = new ArrayList<>();
        for (String language : new String[]{null, "es"}) {
            final boolean spanish = language != null;
            final Properties texts = BundleFiles.properties("MetricHelpBundle", language);
            for (MetricConcept concept : catalog.concepts()) {
                final boolean below = concept.direction() == Direction.HIGHER_IS_BETTER;
                final String side = spanish ? (below ? "debajo del? " : "encima del? ") : (below ? "elow " : "bove ");
                final String text = texts.getProperty(concept.textKey("interpretation"), "");
                concept.thresholds().forEach((metric, thresholds) -> {
                    for (Double value : Arrays.asList(thresholds.warn(), thresholds.error())) {
                        if (value != null && !saysThreshold(text, side, value, spanish)) {
                            missing.add((spanish ? "es" : "en") + ": " + metric + " " + value);
                        }
                    }
                });
            }
        }
        assertEquals(List.of(), missing);
    }

    // As the texts write it: 3.1, 1,000 and 33%, or 3,1, 1.000 and 33 % in Spanish
    private static boolean saysThreshold(String text, String side, double value, boolean spanish) {
        final DecimalFormatSymbols symbols =
                DecimalFormatSymbols.getInstance(spanish ? Locale.of("es", "ES") : Locale.ENGLISH);
        final String plain = new DecimalFormat("#,##0.######", symbols).format(value);
        final String percentage = BigDecimal.valueOf(value).movePointRight(2).stripTrailingZeros().toPlainString();
        final String number = Pattern.quote(plain) + "(?![\\d.,]*\\d| ?%)";
        final String share = Pattern.quote(spanish ? percentage.replace('.', ',') : percentage) + " ?%";
        return Pattern.compile(side + "(" + number + "|" + share + ")").matcher(text).find();
    }

    public void testEssentialConcepts() {
        final Set<String> expected = new TreeSet<>();
        for (String metricId : ESSENTIAL_METRICS) {
            final MetricConcept concept = catalog.conceptFor(metricId);
            assertNotNull(metricId, concept);
            expected.add(concept.id());
        }
        final Set<String> actual = catalog.concepts().stream()
                .filter(MetricConcept::essential)
                .map(MetricConcept::id)
                .collect(Collectors.toCollection(TreeSet::new));
        assertEquals(expected, actual);
    }

    public void testReferencesUseHttps() {
        for (MetricConcept concept : catalog.concepts()) {
            for (Reference reference : concept.references()) {
                assertTrue(concept.id() + ": " + reference.url(), reference.url().startsWith("https://"));
            }
        }
    }

    public void testSizeConceptTexts() {
        CatalogTestSupport.assertConceptTextsComplete(EnumSet.of(QualityAspect.SIZE));
    }

    public void testComplexityCohesionAndEncapsulationConceptTexts() {
        CatalogTestSupport.assertConceptTextsComplete(
                EnumSet.of(QualityAspect.COMPLEXITY, QualityAspect.COHESION, QualityAspect.ENCAPSULATION));
    }

    public void testCouplingInheritancePackageDocumentationAndTestingConceptTexts() {
        CatalogTestSupport.assertConceptTextsComplete(EnumSet.of(QualityAspect.COUPLING, QualityAspect.INHERITANCE,
                QualityAspect.PACKAGE_DESIGN, QualityAspect.DOCUMENTATION, QualityAspect.TESTING));
    }

    public void testEveryConceptHasTexts() {
        CatalogTestSupport.assertConceptTextsComplete(EnumSet.allOf(QualityAspect.class));
    }

    // A text under a key that no concept reads is never shown: an optional field with a typo in its name, a concept
    // that left the catalog
    public void testEveryConceptKeyOfTheBundleIsATextOfAConcept() {
        final Set<String> known = new HashSet<>();
        for (MetricConcept concept : catalog.concepts()) {
            MetricConcept.TEXT_FIELDS.forEach(field -> known.add(concept.textKey(field)));
            MetricConcept.OPTIONAL_TEXT_FIELDS.forEach(field -> known.add(concept.textKey(field)));
        }
        final Set<String> unknown = new TreeSet<>();
        for (String language : new String[]{null, "es"}) {
            for (String key : BundleFiles.properties("MetricHelpBundle", language).stringPropertyNames()) {
                if (key.startsWith("concept.") && !known.contains(key)) {
                    unknown.add(key);
                }
            }
        }
        assertEquals(Set.of(), unknown);
    }

    public void testSharedNoteTextsExist() {
        CatalogTestSupport.assertTextsPresent(Arrays.stream(SharedNote.values()).map(SharedNote::textKey).toList());
        for (SharedNote note : SharedNote.values()) {
            assertNotNull(note.id(), note.text());
        }
    }

    // The help shows these texts as the HTML they are written in, a paragraph for each line
    public void testHelpTextsHaveTheMarkupTheHelpShows() {
        final List<String> problems = new ArrayList<>();
        for (String language : new String[]{null, "es"}) {
            final Properties texts = BundleFiles.properties("MetricHelpBundle", language);
            for (String key : new TreeSet<>(texts.stringPropertyNames())) {
                for (String problem : CatalogTestSupport.markupProblems(key, texts.getProperty(key))) {
                    problems.add((language == null ? "en" : language) + ": " + problem);
                }
            }
        }
        assertTrue(String.join("\n", problems), problems.isEmpty());
    }

    public void testTheMarkupCheckerFindsTheWrongMarkup() {
        final String key = "concept.lines-of-code.details";
        assertEquals(List.of(), CatalogTestSupport.markupProblems(key,
                "<b>Not counted.</b> Blank lines, and <code>a &lt; b</code>.\nSee <a href=\"metric:method.ncloc\">"
                        + "Source Lines of Code</a>:\n<ul><li><i>one</i></li>\n<li>two</li></ul>"));
        assertEquals(List.of(), CatalogTestSupport.markupProblems("concept.lines-of-code.summary",
                "Lines of <code>source</code> text."));
        for (String wrong : List.of("An <em>emphasis</em>.", "A <b>label.\nAnother</b> paragraph.", "<b>Open.",
                "<b><i>Crossed</b></i>.", "Closed</code> only.", "The <init> of a class.", "When a < b.",
                "<b>A list <ul><li>inside</li></ul></b>.", "<li>An item without its list</li>")) {
            assertFalse(wrong, CatalogTestSupport.markupProblems(key, wrong).isEmpty());
        }
        for (String wrong : List.of("Two\nlines.", "A <b>label</b>.", "A <ul><li>list</li></ul>.")) {
            assertFalse(wrong, CatalogTestSupport.markupProblems("concept.lines-of-code.summary", wrong).isEmpty());
        }
        // the description of a profile and when to use it are also one line under the profile chosen in the Calculate
        // Metrics dialog; its details are only in its help
        final String paragraphs = "The rules:\n<ul><li>one</li></ul>\nSee <a href=\"metric:method.ncloc\">"
                + "Source Lines of Code</a>.";
        assertEquals(List.of(), CatalogTestSupport.markupProblems("profile.complexity.details", paragraphs));
        for (String line : List.of("profile.complexity.description", "profile.complexity.when")) {
            assertEquals(List.of(), CatalogTestSupport.markupProblems(line,
                    "The <b>bold</b>, the <i>italic</i> and the <code>a &lt; b</code>."));
            for (String wrong : List.of("Two\nlines.", "A <ul><li>list</li></ul>.", "An <em>emphasis</em>.",
                    "See <a href=\"metric:method.ncloc\">Source Lines of Code</a>.", paragraphs)) {
                assertFalse(wrong, CatalogTestSupport.markupProblems(line, wrong).isEmpty());
            }
        }
        // a text that the help escapes is not HTML
        assertEquals(List.of(), CatalogTestSupport.markupProblems("aspect.size.description", "a < b"));
    }

    // A reference to another metric is a link by its id, with the name the interface gives the metric: the reader
    // finds it in the table and in the filter of the profiles dialog
    public void testTheLinksOfTheHelpTextsGoToMetricsByTheirNames() {
        final Map<String, Metric> metrics = CatalogTestSupport.builtInMetricsById();
        final List<String> problems = new ArrayList<>();
        for (Locale locale : List.of(Locale.ENGLISH, StauLocale.SPANISH)) {
            final Properties texts =
                    BundleFiles.properties("MetricHelpBundle", locale == Locale.ENGLISH ? null : locale.getLanguage());
            for (String key : new TreeSet<>(texts.stringPropertyNames())) {
                problems.addAll(CatalogTestSupport.linkProblems(key, texts.getProperty(key), locale, metrics));
            }
        }
        assertTrue(String.join("\n", problems), problems.isEmpty());
    }

    public void testTheLinkCheckerFindsTheWrongLinks() {
        final Map<String, Metric> metrics = CatalogTestSupport.builtInMetricsById();
        final String key = "concept.lines-of-code.interpretation";
        final String englishName = english(() -> metrics.get("method.ncloc").getDisplayName());
        final String spanishName = spanish(() -> metrics.get("method.ncloc").getDisplayName());
        assertFalse(englishName.equals(spanishName));
        final String link = "Use <a href=\"metric:method.ncloc\">%s</a> instead.";

        assertEquals(List.of(), CatalogTestSupport.linkProblems(key, "No links here.", Locale.ENGLISH, metrics));
        assertEquals(List.of(),
                CatalogTestSupport.linkProblems(key, link.formatted(englishName), Locale.ENGLISH, metrics));
        assertEquals(List.of(),
                CatalogTestSupport.linkProblems(key, link.formatted(spanishName), StauLocale.SPANISH, metrics));

        assertLinkProblem("which is not a metric", key,
                "Use <a href=\"metric:method.no-such-metric\">" + englishName + "</a>.", Locale.ENGLISH, metrics);
        assertLinkProblem("its name is \"" + englishName + "\"", key,
                "Use <a href=\"metric:method.ncloc\">Non-comment lines of code</a>.", Locale.ENGLISH, metrics);
        assertLinkProblem("its name is \"" + spanishName + "\"", key, link.formatted(englishName),
                StauLocale.SPANISH, metrics);
        assertLinkProblem("is a summary and has a link", "concept.lines-of-code.summary",
                link.formatted(englishName), Locale.ENGLISH, metrics);
        // the description of a profile and when to use it are also under the profile chosen in the Calculate Metrics
        // dialog, which follows no link; its details are only in its help
        assertLinkProblem("is shown where no link is followed", "profile.complexity.description",
                link.formatted(englishName), Locale.ENGLISH, metrics);
        assertLinkProblem("is shown where no link is followed", "profile.complexity.when",
                link.formatted(spanishName), StauLocale.SPANISH, metrics);
        assertEquals(List.of(), CatalogTestSupport.linkProblems("profile.complexity.details",
                link.formatted(englishName), Locale.ENGLISH, metrics));
        assertLinkProblem("is not <a href=\"metric:ID\">", key,
                "See <a href=\"https://example.com/\">" + englishName + "</a>.", Locale.ENGLISH, metrics);
        assertLinkProblem("is not <a href=\"metric:ID\">", key,
                "See <a href=\"metric:method.ncloc\" title=\"x\">" + englishName + "</a>.", Locale.ENGLISH, metrics);
        assertLinkProblem("is not closed", key, "See <a href=\"metric:method.ncloc\">" + englishName + ".",
                Locale.ENGLISH, metrics);

        // the mark of a link that keeps its level: only where the help of another level would change it
        final String kept = "Use <a href=\"metric:method.ncloc!\">" + englishName + "</a>.";
        assertEquals(List.of(), CatalogTestSupport.linkProblems(key, kept, Locale.ENGLISH, metrics));
        assertLinkProblem("which is not a metric", key,
                "Use <a href=\"metric:method.no-such-metric!\">" + englishName + "</a>.", Locale.ENGLISH, metrics);
        assertLinkProblem("its name is \"" + spanishName + "\"", key, kept, StauLocale.SPANISH, metrics);
        for (String other : List.of("concept.maximum-operation-size.description", "profile.complexity.details")) {
            assertLinkProblem("never changes it", other, kept, Locale.ENGLISH, metrics);
        }
    }

    // A link goes to the metric of the level shown: there is no more than one
    public void testAConceptHasOneMetricForEachBeginningOfAnId() {
        for (MetricConcept concept : MetricCatalog.getInstance().concepts()) {
            final List<String> levels = concept.metricIds().stream().map(id -> id.substring(0, id.indexOf('.')))
                    .toList();
            assertEquals(concept.id() + " " + concept.metricIds(), Set.copyOf(levels).size(), levels.size());
        }
    }

    private static void assertLinkProblem(String expected, String key, String text, Locale locale,
                                          Map<String, Metric> metrics) {
        final List<String> problems = CatalogTestSupport.linkProblems(key, text, locale, metrics);
        assertEquals(problems.toString(), 1, problems.size());
        assertTrue(problems.get(0), problems.get(0).contains(expected));
        assertTrue(problems.get(0), problems.get(0).startsWith(locale.getLanguage() + ": " + key));
    }

    // The help says after "Totals:" what the Total and Average rows show for each kind of metric: these are the
    // facts its sentences (type.*.description) state, and the names they give the two rows
    public void testTheTotalsTextsSayWhatTheFooterOfTheTableShows() {
        final Map<String, boolean[]> totalAndAverage = Map.of(
                "type.count.description", new boolean[]{true, true},
                "type.average.description", new boolean[]{false, true},
                "type.ratio.description", new boolean[]{false, true},
                "type.score.description", new boolean[]{false, false},
                "type.recursivecount.description", new boolean[]{false, false},
                "type.recursiveratio.description", new boolean[]{false, false});
        final Set<String> kinds = new TreeSet<>();
        for (Metric metric : CatalogTestSupport.builtInMetrics()) {
            final String key = MetricTypeTexts.key(metric.getAggregation(), metric.isRecursive());
            kinds.add(key);
            final boolean[] expected = totalAndAverage.get(key);
            assertNotNull(metric.getId() + " has no text for " + key, expected);
            assertEquals(metric.getId(), expected[0], MetricsResult.hasTotal(metric));
            assertEquals(metric.getId(), expected[1], MetricsResult.hasAverage(metric));
        }
        assertEquals(new TreeSet<>(totalAndAverage.keySet()), kinds);
        english(() -> assertTheTotalsTextsNameTheRows(totalAndAverage, "Total", "Average"));
        spanish(() -> assertTheTotalsTextsNameTheRows(totalAndAverage, "Total", "Media"));
    }

    private static void assertTheTotalsTextsNameTheRows(Map<String, boolean[]> totalAndAverage, String total,
                                                        String average) {
        assertEquals(total, MetroBundle.message("ui.table.row-total"));
        assertEquals(average, MetroBundle.message("ui.table.row-mean"));
        for (String key : totalAndAverage.keySet()) {
            final String text = MetricHelpBundle.message(key);
            assertTrue(text, text.contains(" " + total));
            assertTrue(text, text.contains(" " + average));
        }
    }

    public void testAspectDirectionAndTypeTextsExist() {
        final List<String> keys = new ArrayList<>();
        for (QualityAspect aspect : QualityAspect.values()) {
            keys.add("aspect." + aspect.key() + ".name");
            keys.add("aspect." + aspect.key() + ".description");
        }
        for (Direction direction : Direction.values()) {
            keys.add("direction." + direction.key());
        }
        for (Aggregation aggregation : Aggregation.values()) {
            keys.add(MetricTypeTexts.key(aggregation, false));
        }
        keys.add(MetricTypeTexts.key(Aggregation.SUM, true));
        keys.add(MetricTypeTexts.key(Aggregation.RATIO, true));
        CatalogTestSupport.assertTextsPresent(keys);
    }

    public void testPrebuiltProfileTextsExist() {
        final Set<String> ids = new TreeSet<>();
        for (MetricProvider provider : CatalogTestSupport.builtInProviders()) {
            provider.getPrebuiltProfiles().forEach(profile -> ids.add(profile.getId()));
        }
        final Properties english = BundleFiles.properties("MetricHelpBundle", null);
        final Properties spanish = BundleFiles.properties("MetricHelpBundle", "es");
        final List<String> keys = new ArrayList<>();
        for (String id : ids) {
            keys.add("profile." + id + ".name");
            keys.add("profile." + id + ".description");
            keys.add("profile." + id + ".when");
            keys.add("profile." + id + ".question");
            // only some profiles have details, and those in both languages
            final String details = "profile." + id + ".details";
            if (english.containsKey(details) || spanish.containsKey(details)) {
                keys.add(details);
            }
        }
        CatalogTestSupport.assertTextsPresent(keys);
        assertTrue("Prebuilt profiles missing from DISPLAY_ORDER: " + ids,
                PrebuiltMetricProfile.DISPLAY_ORDER.containsAll(ids));
    }
}
