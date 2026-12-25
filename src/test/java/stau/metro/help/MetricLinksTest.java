package stau.metro.help;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.catalog.MetricCatalog;
import stau.metro.metrics.classes.ClassMetrics;

public class MetricLinksTest extends BasePlatformTestCase {

    public void testALinkNamesItsMetricById() {
        assertEquals("class.wmc", MetricLinks.metricId("metric:class.wmc"));
        assertNull(MetricLinks.metricId("metric:"));
        assertNull(MetricLinks.metricId("https://en.wikipedia.org/wiki/Cyclomatic_complexity"));
        assertNull(MetricLinks.metricId("class.wmc"));
    }

    // The mark says something of the link, and is no part of the id
    public void testALinkThatKeepsItsLevel() {
        assertEquals("method.ncloc", MetricLinks.metricId("metric:method.ncloc!"));
        assertEquals("method.ncloc", MetricLinks.target("metric:method.ncloc!").getId());
        assertNull(MetricLinks.metricId("metric:!"));
        assertTrue(MetricLinks.keepsLevel("metric:method.ncloc!"));
        assertFalse(MetricLinks.keepsLevel("metric:method.ncloc"));
        assertFalse(MetricLinks.keepsLevel("https://example.org/!"));
    }

    // Of the same concept as the one linked, in the level of the one shown
    public void testTheMetricOfTheLevelShown() {
        assertEquals("project.loc-test", idAtLevel("package.loc-test", "project.test-ratio"));
        assertEquals("package.loc-test", idAtLevel("package.loc-test", "package.test-ratio"));
        assertEquals("package-recursive.classes", idAtLevel("package.classes", "package-recursive.leaf-classes"));
        assertEquals("class.loc", idAtLevel("method.loc", "class.cloc"));
        // no metric counts the statements of a project
        assertEquals("method.statements", idAtLevel("method.statements", "project.cloc"));
        assertEquals("class.statements", idAtLevel("method.statements", "class.cloc"));
        // the text of the maximum operation size, a metric of classes alone, speaks of one method
        assertEquals("method.statements", idAtLevel("method.statements", "class.osmax"));
        assertEquals("other.metric", idAtLevel("other.metric", "class.osmax"));
    }

    // The lines of code of an element are one concept, and those of a package, a module or the project another
    public void testTheMetricOfAConceptWithAnotherForTheLevelsAbove() {
        assertEquals("package.loc", idAtLevel("method.loc", "package.cloc"));
        assertEquals("package-recursive.loc", idAtLevel("method.loc", "package-recursive.cloc"));
        assertEquals("module.loc", idAtLevel("method.loc", "module.cloc"));
        assertEquals("project.loc", idAtLevel("method.loc", "project.cloc"));
        assertEquals("filetype.loc", idAtLevel("method.loc", "filetype.comment-ratio"));
        assertEquals("project.ncloc", idAtLevel("method.ncloc", "project.cloc"));
    }

    private static String idAtLevel(String id, String shownId) {
        return MetricLinks.idAtLevel(id, shownId, MetricCatalog.getInstance().conceptFor(shownId));
    }

    public void testTheTargetIsTheRegisteredMetric() {
        assertEquals(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY.getId(), MetricLinks.target("metric:class.wmc").getId());
        assertNull(MetricLinks.target("metric:class.no-such-metric"));
        assertNull(MetricLinks.target("https://example.org/class.wmc"));
    }
}
