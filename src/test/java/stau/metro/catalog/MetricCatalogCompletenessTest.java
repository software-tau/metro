package stau.metro.catalog;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.core.MetricProvider;
import stau.metro.core.PrebuiltMetricProfile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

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
        final List<String> keys = new ArrayList<>();
        for (String id : ids) {
            keys.add("profile." + id + ".name");
            keys.add("profile." + id + ".description");
            keys.add("profile." + id + ".when");
            keys.add("profile." + id + ".question");
        }
        CatalogTestSupport.assertTextsPresent(keys);
        assertTrue("Prebuilt profiles missing from DISPLAY_ORDER: " + ids,
                PrebuiltMetricProfile.DISPLAY_ORDER.containsAll(ids));
    }
}
