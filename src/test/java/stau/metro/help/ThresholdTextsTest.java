package stau.metro.help;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.catalog.Direction;
import stau.metro.catalog.MetricCatalog;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.testutil.TestMetric;
import stau.metro.thresholds.ThresholdResolver;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

public class ThresholdTextsTest extends BasePlatformTestCase {

    public void testRatioThresholdsAreShownAsPercentages() {
        final Metric ratio = ClassMetrics.COMMENT_RATIO;
        final MetricInstance instance = new MetricInstance(ratio);
        instance.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(20));
        instance.setThreshold(Side.BELOW, ThresholdLevel.ERROR, new ThresholdSetting.Custom(10));
        final String line = english(() -> ThresholdTexts.effectiveThresholds(instance));
        assertNotNull(line);
        assertTrue(line, line.contains("Warning < " + english(() -> MetricValueFormat.formatInText(ratio, 0.2))));
        assertTrue(line, line.contains("Error < " + english(() -> MetricValueFormat.formatInText(ratio, 0.1))));
        assertTrue(line, MetricValueFormat.formatInText(ratio, 0.2).endsWith("%"));
        // the reference thresholds of a ratio, which the catalog has as fractions
        assertEquals("Higher is better · Warning < 33%", english(
                () -> ThresholdTexts.effectiveThresholds(new MetricInstance(ClassMetrics.TIGHT_CLASS_COHESION))));
    }

    public void testSingleLevelThresholdIsShownAlone() {
        final MetricInstance lcom = new MetricInstance(ClassMetrics.LACK_OF_COHESION_OF_METHODS);
        assertEquals("Higher is worse · Warning > 1", english(() -> ThresholdTexts.effectiveThresholds(lcom)));
    }

    // The help of a metric says the same as the header of its column and, besides, that a metric has no direction
    public void testTheHelpLineSaysThatAMetricIsInformative() {
        final MetricInstance neutral = new MetricInstance(ClassMetrics.CLASS_SIZE_ATTRIBUTES);
        assertEquals(Direction.NEUTRAL, MetricCatalog.getInstance().conceptFor(neutral.getMetric()).direction());
        assertNull(ThresholdTexts.effectiveThresholds(neutral));
        assertEquals("Informative: no good or bad direction", english(() -> ThresholdTexts.helpThresholds(neutral)));
        assertEquals("Informativa: sin dirección buena ni mala",
                spanish(() -> ThresholdTexts.helpThresholds(neutral)));
    }

    // A value beyond a threshold of the profile is marked: the help does not call its metric informative then
    public void testTheHelpLineOfANeutralMetricWithThresholdsOfTheProfileIsThatOfTheHeader() {
        final MetricInstance neutral = new MetricInstance(ClassMetrics.CLASS_SIZE_ATTRIBUTES);
        neutral.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(30));
        assertEquals("Warning > 30 (custom threshold)", english(() -> ThresholdTexts.effectiveThresholds(neutral)));
        assertEquals("Warning > 30 (custom threshold)", english(() -> ThresholdTexts.helpThresholds(neutral)));
        assertEquals("Aviso > 30 (umbral propio)", spanish(() -> ThresholdTexts.helpThresholds(neutral)));

        neutral.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, ThresholdSetting.OFF);
        assertEquals("Informative: no good or bad direction", english(() -> ThresholdTexts.helpThresholds(neutral)));
    }

    public void testTheHelpLineOfAMetricWithDirectionIsThatOfTheHeader() {
        final MetricInstance instance = new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        english(() -> {
            assertEquals("Higher is worse · Warning > 10 · Error > 20", ThresholdTexts.helpThresholds(instance));
            instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
            assertEquals("Higher is worse · Warning > 12 (custom threshold) · Error > 20",
                    ThresholdTexts.helpThresholds(instance));
            instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, ThresholdSetting.OFF);
            instance.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, ThresholdSetting.OFF);
            assertEquals("Higher is worse · Thresholds off", ThresholdTexts.helpThresholds(instance));
            assertEquals("Higher is better · No reference threshold",
                    ThresholdTexts.helpThresholds(new MetricInstance(ClassMetrics.PERCENT_METHODS_JAVADOCED)));
        });
    }

    public void testAMetricOutsideTheCatalogHasNoHelpLineWithoutThresholds() {
        final MetricInstance instance = new MetricInstance(TestMetric.outsideCatalog(MetricLevel.CLASS));
        assertNull(ThresholdTexts.helpThresholds(instance));
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(7));
        assertEquals("Warning > 7 (custom threshold)", english(() -> ThresholdTexts.helpThresholds(instance)));
    }

    // The verdict of a value in words, in the help of a metric opened from a row and in the tooltip of a hint
    public void testTheValueSentenceSaysWhichThresholdItIsBeyond() {
        final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricInstance instance = new MetricInstance(metric);
        english(() -> {
            assertEquals("1,023: beyond the error threshold (> 20)",
                    ThresholdTexts.valueSentence(metric, 1023, ThresholdResolver.assess(instance, 1023.0)));
            assertEquals("12: beyond the warning threshold (> 10)",
                    ThresholdTexts.valueSentence(metric, 12, ThresholdResolver.assess(instance, 12.0)));
            assertEquals("4: not beyond any threshold (warning > 10, error > 20)",
                    ThresholdTexts.valueSentence(metric, 4, ThresholdResolver.assess(instance, 4.0)));
            assertEquals("500", ThresholdTexts.valueSentence(MethodMetrics.LINES_OF_CODE, 500,
                    ThresholdResolver.assess(new MetricInstance(MethodMetrics.LINES_OF_CODE), 500.0)));
        });
        final Metric ratio = ClassMetrics.TIGHT_CLASS_COHESION;
        assertEquals("18\u00A0%: rebasa el umbral de aviso (< 33\u00A0%)",
                spanish(() -> ThresholdTexts.valueSentence(ratio, 0.18,
                        ThresholdResolver.assess(new MetricInstance(ratio), 0.18))));
    }

    // The value and the words of the tooltip of its cell, as the comparison and Evolution show it
    public void testTheValueLineHasTheWordsOfTheCellTooltip() {
        final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricInstance instance = new MetricInstance(metric);
        english(() -> {
            assertEquals("23 > error 20 · reference threshold",
                    ThresholdTexts.valueLine(metric, 23, ThresholdResolver.assess(instance, 23.0)));
            assertEquals("12 > warning 10 · reference threshold",
                    ThresholdTexts.valueLine(metric, 12, ThresholdResolver.assess(instance, 12.0)));
            assertEquals("4 · OK · warning > 10, error > 20",
                    ThresholdTexts.valueLine(metric, 4, ThresholdResolver.assess(instance, 4.0)));
            assertEquals("500", ThresholdTexts.valueLine(MethodMetrics.LINES_OF_CODE, 500,
                    ThresholdResolver.assess(new MetricInstance(MethodMetrics.LINES_OF_CODE), 500.0)));
        });
        final Metric ratio = ClassMetrics.TIGHT_CLASS_COHESION;
        assertEquals("18\u00A0% < aviso 33\u00A0% · umbral de referencia",
                spanish(() -> ThresholdTexts.valueLine(ratio, 0.18,
                        ThresholdResolver.assess(new MetricInstance(ratio), 0.18))));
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
            assertEquals("23 > error 20 · reference threshold",
                    ThresholdTexts.cellTooltip(metric, 23, ThresholdResolver.assess(instance, 23.0)));
            assertEquals("12 > warning 10 · reference threshold",
                    ThresholdTexts.cellTooltip(metric, 12, ThresholdResolver.assess(instance, 12.0)));
            assertEquals("OK · warning > 10, error > 20",
                    ThresholdTexts.cellTooltip(metric, 4, ThresholdResolver.assess(instance, 4.0)));
            return null;
        });
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(11));
        assertEquals("12 > aviso 11 · umbral propio", StauLocale.withOverride(StauLocale.SPANISH,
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

    public void testAPercentageLimitWithThreeDecimalsIsWrittenAsTheOthers() {
        final Metric ratio = ClassMetrics.COMMENT_RATIO;
        assertEquals("12.255%", english(() -> ThresholdTexts.formatLimit(ratio, 0.12255)));
        assertEquals("12,255\u00A0%", StauLocale.withOverride(StauLocale.SPANISH,
                () -> ThresholdTexts.formatLimit(ratio, 0.12255)));
    }

    public void testFractionalCustomLimitOfACountMetricKeepsItsDecimals() {
        final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricInstance instance = new MetricInstance(metric);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(2.5));
        final String limit = MetricValueFormat.format(metric, 2.5, true);
        assertFalse(limit, "2".equals(limit));
        english(() -> {
            assertEquals("Higher is worse · Warning > " + limit + " (custom threshold) · Error > 20",
                    ThresholdTexts.effectiveThresholds(instance));
            assertEquals("Warning > " + limit + " (custom threshold) · Error > 20",
                    ThresholdTexts.limitsSummary(instance));
            assertEquals("3 > warning " + limit + " · custom threshold",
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
