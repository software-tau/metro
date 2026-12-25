package stau.metro.core;

import stau.metro.catalog.CatalogTestSupport;
import stau.metro.testutil.BundleFiles;
import stau.metro.testutil.PlainTestCase;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

public class MetricDefinitionTest extends PlainTestCase {

    public void testIdsAreUnique() {
        final Set<String> seen = new HashSet<>();
        final List<String> duplicates = new ArrayList<>();
        for (Metric metric : CatalogTestSupport.builtInMetrics()) {
            if (!seen.add(metric.getId())) {
                duplicates.add(metric.getId());
            }
        }
        assertEquals("Duplicated ids", List.of(), duplicates);
    }

    public void testComputationFormMatchesTheLevelOfTheMetric() {
        final List<String> mismatches = new ArrayList<>();
        final Set<Class<?>> formsSeen = new HashSet<>();
        for (Metric metric : CatalogTestSupport.builtInMetrics()) {
            final MetricComputation computation = metric.createComputation();
            final MetricLevel level = metric.getLevel();
            // a RunAccumulator fits every level (a value that depends on other files); a measure only its own
            final Class<?> measureOfLevel = switch (level) {
                case METHOD -> MethodMeasure.class;
                case CLASS, INTERFACE -> ClassMeasure.class;
                case PACKAGE, MODULE, PROJECT, FILE_TYPE -> RunAccumulator.class;
            };
            if (computation instanceof RunAccumulator) {
                formsSeen.add(RunAccumulator.class);
            } else if (measureOfLevel.isInstance(computation)) {
                formsSeen.add(measureOfLevel);
            } else {
                mismatches.add(metric.getId() + ": " + computation.getClass().getSimpleName() + " on " + level);
            }
        }
        assertEquals("Form and level do not match", List.of(), mismatches);
        assertEquals(Set.of(MethodMeasure.class, ClassMeasure.class, RunAccumulator.class), formsSeen);
    }

    public void testEveryTextKeyResolvesInBothLanguages() {
        final Properties english = BundleFiles.properties("MetricNamesBundle", null);
        final Properties spanish = BundleFiles.properties("MetricNamesBundle", "es");
        final List<String> missing = new ArrayList<>();
        for (Metric metric : CatalogTestSupport.builtInMetrics()) {
            final MetricDefinition definition = (MetricDefinition) metric;
            for (String suffix : List.of(".name", ".abbreviation")) {
                final String key = definition.getId() + suffix;
                if (!english.containsKey(key)) {
                    missing.add("en " + key);
                }
                if (!spanish.containsKey(key)) {
                    missing.add("es " + key);
                }
            }
        }
        assertEquals("Missing keys", List.of(), missing);
    }

    public void testEqualityIsById() {
        final MetricDefinition first = definition("Same", Aggregation.SUM);
        final MetricDefinition second = MetricDefinition.define("Same", MetricLevel.PACKAGE, Aggregation.NONE, m -> null);
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertFalse(first.equals(definition("Other", Aggregation.SUM)));
    }

    private static final RunInput<String> INPUT_A = RunInput.of("a", context -> "a");
    private static final RunInput<String> INPUT_B = RunInput.of("b", context -> "b");

    public void testRequiringKeepsEverythingElse() {
        final MethodMeasure calculator = (method, context, out) -> {
        };
        final MetricDefinition plain = MetricDefinition.define("Id", MetricLevel.CLASS, Aggregation.AVERAGE, m -> calculator);
        final MetricDefinition copy = plain.requiring(INPUT_A);
        assertSame(calculator, plain.createComputation());
        assertSame(calculator, copy.createComputation());
        assertEquals(List.of(), plain.getInputs());
        assertEquals(List.of(INPUT_A), copy.getInputs());
        assertEquals(plain.getId(), copy.getId());
        assertEquals(plain.getLevel(), copy.getLevel());
        assertEquals(plain.getAggregation(), copy.getAggregation());
        assertEquals(plain.isRecursive(), copy.isRecursive());
        assertEquals(plain, copy);
        assertEquals("Id", copy.toString());
    }

    public void testRecursiveIsOnlyForPackageSumsAndRatios() {
        assertTrue(define(MetricLevel.PACKAGE, Aggregation.SUM).recursive().isRecursive());
        assertTrue(define(MetricLevel.PACKAGE, Aggregation.RATIO).recursive().isRecursive());
        assertFalse(define(MetricLevel.PACKAGE, Aggregation.SUM).isRecursive());
        for (MetricDefinition invalid : List.of(
                define(MetricLevel.METHOD, Aggregation.SUM), define(MetricLevel.MODULE, Aggregation.RATIO),
                define(MetricLevel.PACKAGE, Aggregation.AVERAGE), define(MetricLevel.PACKAGE, Aggregation.NONE))) {
            try {
                invalid.recursive();
                fail("recursive() should be rejected for " + invalid.getLevel() + " " + invalid.getAggregation());
            } catch (IllegalStateException expected) {
                // expected
            }
        }
    }

    public void testRequiringAddsInputsInOrder() {
        assertEquals(List.of(), define(MetricLevel.PACKAGE, Aggregation.SUM).getInputs());
        assertEquals(List.of(INPUT_A, INPUT_B),
                define(MetricLevel.PACKAGE, Aggregation.SUM).requiring(INPUT_A).requiring(INPUT_B, INPUT_A).getInputs());
    }

    public void testRecursiveAndRequiringChainInAnyOrder() {
        final MetricDefinition first = define(MetricLevel.PACKAGE, Aggregation.SUM).recursive().requiring(INPUT_A);
        assertTrue(first.isRecursive());
        assertEquals(List.of(INPUT_A), first.getInputs());
        final MetricDefinition second = define(MetricLevel.PACKAGE, Aggregation.SUM).requiring(INPUT_A).recursive();
        assertTrue(second.isRecursive());
        assertEquals(List.of(INPUT_A), second.getInputs());
    }

    private static MetricDefinition define(MetricLevel level, Aggregation aggregation) {
        return MetricDefinition.define("Id", level, aggregation, m -> null);
    }

    private static MetricDefinition definition(String id, Aggregation aggregation) {
        return MetricDefinition.define(id, MetricLevel.CLASS, aggregation, m -> null);
    }
}
