package stau.metro.help;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.catalog.Direction;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.catalog.QualityAspect;
import stau.metro.catalog.Thresholds;
import stau.metro.core.Metric;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.thresholds.ThresholdResolver;

import java.util.List;
import java.util.Map;

import static stau.metro.testutil.Languages.english;

public class ThresholdTextsTest extends BasePlatformTestCase {

    public void testRatioThresholdsAreShownAsPercentages() {
        final Metric ratio = ClassMetrics.COMMENT_RATIO;
        final MetricConcept concept = new MetricConcept("test", QualityAspect.DOCUMENTATION, Direction.HIGHER_IS_BETTER,
                false, List.of(ratio.getId()), Map.of(ratio.getId(), Thresholds.of(0.2, 0.1)), List.of());
        final String line = english(() -> ThresholdTexts.directionAndThresholds(ratio, concept,
                value -> MetricValueFormat.format(ratio, value)));
        assertNotNull(line);
        assertTrue(line, line.contains("Warning < " + MetricValueFormat.format(ratio, 0.2)));
        assertTrue(line, line.contains("Error < " + MetricValueFormat.format(ratio, 0.1)));
        assertTrue(line, MetricValueFormat.format(ratio, 0.2).endsWith("%"));
    }

    public void testSingleLevelThresholdIsShownAlone() {
        final Metric lcom = ClassMetrics.LACK_OF_COHESION_OF_METHODS;
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(lcom);
        final String line = english(() -> ThresholdTexts.directionAndThresholds(lcom, concept,
                value -> MetricValueFormat.format(lcom, value)));
        assertEquals("Higher is worse · Warning > 1", line);
    }

    public void testHeaderSaysWhenADirectionalMetricHasNoThreshold() {
        final MetricInstance instance = new MetricInstance(ClassMetrics.PERCENT_METHODS_JAVADOCED);
        assertEquals("Higher is better · No reference threshold",
                english(() -> ThresholdTexts.effectiveThresholds(instance)));
        assertEquals("—", english(() -> ThresholdTexts.limitsSummary(instance)));
    }

    public void testCellTooltips() {
        final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricInstance instance = new MetricInstance(metric);
        english(() -> {
            assertEquals("23 > error 20 · reference value",
                    ThresholdTexts.cellTooltip(metric, 23, ThresholdResolver.assess(instance, 23.0)));
            assertEquals("12 > warning 10 · reference value",
                    ThresholdTexts.cellTooltip(metric, 12, ThresholdResolver.assess(instance, 12.0)));
            assertEquals("OK · warning > 10, error > 20",
                    ThresholdTexts.cellTooltip(metric, 4, ThresholdResolver.assess(instance, 4.0)));
            return null;
        });
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(11));
        assertEquals("12 > aviso 11 · tu perfil", StauLocale.withOverride(StauLocale.SPANISH,
                () -> ThresholdTexts.cellTooltip(metric, 12, ThresholdResolver.assess(instance, 12.0))));
        assertNull(ThresholdTexts.cellTooltip(MethodMetrics.LINES_OF_CODE, 500,
                ThresholdResolver.assess(new MetricInstance(MethodMetrics.LINES_OF_CODE), 500.0)));
    }

    public void testSpanishHeaderThresholds() {
        final MetricInstance instance = new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        final String line = StauLocale.withOverride(StauLocale.SPANISH,
                () -> ThresholdTexts.effectiveThresholds(instance));
        assertEquals("Más alto es peor · Aviso > 10 · Error > 20", line);
    }

    public void testFractionalCustomLimitOfACountMetricKeepsItsDecimals() {
        final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricInstance instance = new MetricInstance(metric);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(2.5));
        final String limit = MetricValueFormat.format(metric, 2.5, true);
        assertFalse(limit, "2".equals(limit));
        english(() -> {
            assertEquals("Higher is worse · Warning > " + limit + " (your profile) · Error > 20",
                    ThresholdTexts.effectiveThresholds(instance));
            assertEquals("Warning > " + limit + " (your profile) · Error > 20",
                    ThresholdTexts.limitsSummary(instance));
            assertEquals("3 > warning " + limit + " · your profile",
                    ThresholdTexts.cellTooltip(metric, 3, ThresholdResolver.assess(instance, 3.0)));
            assertEquals("OK · warning > " + limit + ", error > 20",
                    ThresholdTexts.cellTooltip(metric, 2, ThresholdResolver.assess(instance, 2.0)));
            return null;
        });
    }

    // G-10: a limit shows the decimals it has
    public void testALimitShowsEveryDecimalItNeeds() {
        english(() -> {
            assertEquals("10.125", ThresholdTexts.formatLimit(MethodMetrics.CYCLOMATIC_COMPLEXITY, 10.125));
            assertEquals("12.255%", ThresholdTexts.formatLimit(ClassMetrics.PERCENT_METHODS_JAVADOCED, 0.12255));
            assertEquals("12.25%", ThresholdTexts.formatLimit(ClassMetrics.PERCENT_METHODS_JAVADOCED, 0.1225));
            assertEquals("2.50", ThresholdTexts.formatLimit(MethodMetrics.CYCLOMATIC_COMPLEXITY, 2.5));
            assertEquals("10", ThresholdTexts.formatLimit(MethodMetrics.CYCLOMATIC_COMPLEXITY, 10));
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            assertEquals("10,125", ThresholdTexts.formatLimit(MethodMetrics.CYCLOMATIC_COMPLEXITY, 10.125));
            return null;
        });
    }

    public void testHeaderSaysWhenTheReferenceThresholdsAreSwitchedOff() {
        final MetricInstance instance = new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, ThresholdSetting.OFF);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, ThresholdSetting.OFF);
        assertEquals("Higher is worse · Thresholds off",
                english(() -> ThresholdTexts.effectiveThresholds(instance)));
        assertEquals("Más alto es peor · Umbrales desactivados", StauLocale.withOverride(StauLocale.SPANISH,
                () -> ThresholdTexts.effectiveThresholds(instance)));
    }
}
