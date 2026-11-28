package stau.metro.catalog;

import junit.framework.TestCase;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class MetricCatalogLoaderTest extends TestCase {

    static final String VALID = """
            <catalog>
              <concept id="cyclomatic-complexity" aspect="COMPLEXITY" direction="HIGHER_IS_WORSE" essential="true">
                <metric id="method.cc" warn="10" error="20"/>
                <ref title="Wikipedia — Cyclomatic complexity" url="https://en.wikipedia.org/wiki/Cyclomatic_complexity"/>
              </concept>
              <concept id="lines-of-code" aspect="SIZE" direction="NEUTRAL">
                <metric id="method.loc"/>
                <metric id="class.loc"/>
              </concept>
            </catalog>
            """;

    static List<MetricConcept> load(String xml) throws CatalogFormatException {
        return MetricCatalogLoader.load(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    private static void assertRejected(String xml, String expectedMessagePart) {
        try {
            load(xml);
            fail("Expected CatalogFormatException containing: " + expectedMessagePart);
        } catch (CatalogFormatException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(expectedMessagePart));
        }
    }

    public void testParsesConceptsInOrder() throws CatalogFormatException {
        final List<MetricConcept> concepts = load(VALID);
        assertEquals(2, concepts.size());
        final MetricConcept complexity = concepts.get(0);
        assertEquals("cyclomatic-complexity", complexity.id());
        assertEquals(QualityAspect.COMPLEXITY, complexity.aspect());
        assertEquals(Direction.HIGHER_IS_WORSE, complexity.direction());
        assertTrue(complexity.essential());
        assertEquals(List.of("method.cc"), complexity.metricIds());
        assertEquals(Thresholds.of(10, 20), complexity.thresholdsFor("method.cc"));
        assertEquals(List.of(new Reference("Wikipedia — Cyclomatic complexity",
                "https://en.wikipedia.org/wiki/Cyclomatic_complexity")), complexity.references());
        final MetricConcept linesOfCode = concepts.get(1);
        assertFalse(linesOfCode.essential());
        assertEquals(List.of("method.loc", "class.loc"), linesOfCode.metricIds());
        assertNull(linesOfCode.thresholdsFor("method.loc"));
        assertEquals("concept.lines-of-code.summary", linesOfCode.textKey("summary"));
    }

    public void testRejectsUnknownAspect() {
        assertRejected(VALID.replace("aspect=\"SIZE\"", "aspect=\"SIZES\""), "SIZES");
    }

    public void testRejectsMetricInTwoConcepts() {
        assertRejected(VALID.replace("class.loc", "method.cc"), "method.cc");
    }

    public void testRejectsDuplicateConceptId() {
        assertRejected(VALID.replace("id=\"lines-of-code\"", "id=\"cyclomatic-complexity\""), "cyclomatic-complexity");
    }

    public void testAcceptsWarningOnly() throws CatalogFormatException {
        final MetricConcept concept = load(VALID.replace(" error=\"20\"", "")).get(0);
        assertEquals(Thresholds.warnOnly(10), concept.thresholdsFor("method.cc"));
    }

    public void testAcceptsErrorOnly() throws CatalogFormatException {
        final MetricConcept concept = load(VALID.replace(" warn=\"10\"", "")).get(0);
        assertEquals(Thresholds.errorOnly(20), concept.thresholdsFor("method.cc"));
    }

    public void testRejectsNonNumericThreshold() {
        assertRejected(VALID.replace("warn=\"10\"", "warn=\"ten\""), "method.cc");
    }

    public void testRejectsConceptWithoutMetrics() {
        assertRejected(VALID.replace("<metric id=\"method.loc\"/>", "")
                .replace("<metric id=\"class.loc\"/>", ""), "lines-of-code");
    }

    public void testRejectsMalformedXml() {
        assertRejected("<catalog><concept", "Cannot parse");
    }
}
