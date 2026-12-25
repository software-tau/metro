package stau.metro.ui.profile;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;

import java.util.List;
import java.util.Locale;

public class MetricFilterTest extends BasePlatformTestCase {

    public void testFindsMetricByAspectName() {
        assertTrue(StauLocale.withOverride(Locale.ENGLISH, () -> MetricFilter.accepts(
                ClassMetrics.COUPLING_BETWEEN_OBJECTS, List.of("coupling"))));
        assertTrue(StauLocale.withOverride(StauLocale.SPANISH, () -> MetricFilter.accepts(
                ClassMetrics.COUPLING_BETWEEN_OBJECTS, List.of("acoplamiento"))));
    }

    // The field says that it filters by the help: a word of what a metric is for finds it too
    public void testFindsAMetricByAnyPartOfItsHelp() {
        assertTrue(StauLocale.withOverride(Locale.ENGLISH, () -> MetricFilter.accepts(
                MethodMetrics.EMPTY_CATCHES, List.of("swallows"))));
        assertTrue(StauLocale.withOverride(StauLocale.SPANISH, () -> MetricFilter.accepts(
                MethodMetrics.EMPTY_CATCHES, List.of("traga"))));
    }

    public void testSpanishSearchIgnoresAccents() {
        // "Tamaño" is the Spanish name of the SIZE aspect
        assertTrue(StauLocale.withOverride(StauLocale.SPANISH, () -> MetricFilter.accepts(
                MethodMetrics.LINES_OF_CODE, List.of("tamano"))));
    }

    public void testEveryTokenMustMatch() {
        assertTrue(StauLocale.withOverride(Locale.ENGLISH, () -> MetricFilter.accepts(
                ClassMetrics.COUPLING_BETWEEN_OBJECTS, List.of("CBO", "coupling"))));
        assertFalse(StauLocale.withOverride(Locale.ENGLISH, () -> MetricFilter.accepts(
                ClassMetrics.COUPLING_BETWEEN_OBJECTS, List.of("CBO", "zzzz"))));
    }

    public void testNormalization() {
        assertEquals("complejidad ciclomatica", MetricFilter.normalizeForSearch("Complejidad Ciclomática"));
    }

    public void testQuotesGroupWordsAndAreDropped() {
        assertEquals(List.of("a b", "c"), MetricFilter.tokenize("\"a b\" c"));
        assertEquals(List.of("a b", "c"), MetricFilter.tokenize("'a b'   c"));
        assertEquals(List.of("ab"), MetricFilter.tokenize("a\"\"b"));
        assertEquals(List.of("a b c"), MetricFilter.tokenize("\"a b c"));
        assertEquals(List.of(), MetricFilter.tokenize("  \"\"  "));
    }
}
