package stau.metro.catalog;

import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.PlainTestCase;

import java.util.List;
import java.util.Map;

public class MetricCatalogTest extends PlainTestCase {

    private MetricCatalog catalog;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        catalog = new MetricCatalog(MetricCatalogLoaderTest.load(MetricCatalogLoaderTest.VALID));
    }

    public void testFindsConceptOfAMetric() {
        final MetricConcept concept = catalog.conceptFor(MethodMetrics.LINES_OF_CODE);
        assertNotNull(concept);
        assertEquals("lines-of-code", concept.id());
        assertSame(concept, catalog.conceptFor("class.loc"));
    }

    public void testUnknownMetricHasNoConcept() {
        assertNull(catalog.conceptFor(MethodMetrics.NUM_PARAMETERS));
        assertNull(catalog.thresholdsFor(MethodMetrics.NUM_PARAMETERS));
    }

    public void testThresholdsOfAMetric() {
        assertEquals(Thresholds.of(10, 20), catalog.thresholdsFor(MethodMetrics.CYCLOMATIC_COMPLEXITY));
        assertNull(catalog.thresholdsFor(MethodMetrics.LINES_OF_CODE));
    }

    public void testConceptsAreGroupedByAspectInEnumOrder() {
        final Map<QualityAspect, List<MetricConcept>> byAspect = catalog.conceptsByAspect();
        assertEquals(List.of(QualityAspect.SIZE, QualityAspect.COMPLEXITY), List.copyOf(byAspect.keySet()));
        assertEquals("cyclomatic-complexity", byAspect.get(QualityAspect.COMPLEXITY).get(0).id());
    }
}
