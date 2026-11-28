package stau.metro.ui.thresholds;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Source;

import java.util.List;
import java.util.Locale;

public class ThresholdInputTest extends BasePlatformTestCase {

    public void testParseReadsTheNumberFormatOfThePluginLanguage() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals(12.5, ThresholdInput.parse("12.5"), 0.0);
            assertEquals(12.5, ThresholdInput.parse("  12.5 "), 0.0);
            assertEquals(-3.0, ThresholdInput.parse("-3"), 0.0);
            assertNull(ThresholdInput.parse("1,000"));
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            assertEquals(12.5, ThresholdInput.parse("12,5"), 0.0);
            assertNull(ThresholdInput.parse("1.000"));
            return null;
        });
    }

    public void testParseRejectsTextThatIsNotWhollyAFiniteNumber() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            for (String text : new String[]{"", "   ", "abc", "12abc", "1 2", "NaN", "Infinity", "-Infinity", "∞"}) {
                assertNull(text, ThresholdInput.parse(text));
            }
            return null;
        });
    }

    public void testCountsAndRatiosCannotBeNegative() {
        assertTrue(ThresholdInput.isAllowed(ClassMetrics.LINES_OF_CODE, 0));
        assertFalse(ThresholdInput.isAllowed(ClassMetrics.LINES_OF_CODE, -1));
        assertTrue(ThresholdInput.isAllowed(ClassMetrics.COMMENT_RATIO, 150));
        assertFalse(ThresholdInput.isAllowed(ClassMetrics.COMMENT_RATIO, -0.5));
    }

    public void testAveragesAndMetricsWithoutAggregationAllowNegativeValues() {
        assertTrue(ThresholdInput.isAllowed(ModuleMetrics.AVERAGE_CYCLOMATIC_COMPLEXITY, -2));
        assertTrue(ThresholdInput.isAllowed(ClassMetrics.DEPTH_OF_INHERITANCE, -2));
    }

    public void testInvalidKeyNamesTheReasonPerKindOfMetric() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("threshold.editor.invalid.number", ThresholdInput.invalidKey(ClassMetrics.LINES_OF_CODE, "x"));
            assertEquals("threshold.editor.invalid.count", ThresholdInput.invalidKey(ClassMetrics.LINES_OF_CODE, "-1"));
            assertEquals("threshold.editor.invalid.ratio", ThresholdInput.invalidKey(ClassMetrics.COMMENT_RATIO, "-1"));
            assertEquals("threshold.editor.invalid.number", ThresholdInput.invalidKey(ClassMetrics.COMMENT_RATIO, "NaN"));
            return null;
        });
    }

    public void testParseAllowedCombinesBoth() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals(5.0, ThresholdInput.parseAllowed(ClassMetrics.LINES_OF_CODE, "5"), 0.0);
            assertNull(ThresholdInput.parseAllowed(ClassMetrics.LINES_OF_CODE, "-5"));
            assertNull(ThresholdInput.parseAllowed(ClassMetrics.LINES_OF_CODE, "Infinity"));
            assertEquals(-5.0, ThresholdInput.parseAllowed(ClassMetrics.DEPTH_OF_INHERITANCE, "-5"), 0.0);
            return null;
        });
    }

    public void testRatiosAreTheMetricsAggregatedAsRatio() {
        assertTrue(ThresholdInput.isRatio(ClassMetrics.COMMENT_RATIO));
        assertFalse(ThresholdInput.isRatio(ClassMetrics.LINES_OF_CODE));
    }

    public void testToPercentAvoidsFloatingPointNoise() {
        assertEquals(7.0, ThresholdInput.toPercent(0.07), 0.0);
        assertEquals(29.0, ThresholdInput.toPercent(0.29), 0.0);
        assertEquals(0.0, ThresholdInput.toPercent(0.0), 0.0);
        assertEquals(150.0, ThresholdInput.toPercent(1.5), 0.0);
    }

    public void testFormatNumberUsesThePluginLanguageWithoutGroupingOrTrailingZeros() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("12.5", ThresholdInput.formatNumber(12.5));
            assertEquals("10", ThresholdInput.formatNumber(10.0));
            assertEquals("1234567", ThresholdInput.formatNumber(1234567.0));
            assertEquals("-0.25", ThresholdInput.formatNumber(-0.25));
            assertEquals("29", ThresholdInput.formatNumber(ThresholdInput.toPercent(0.29)));
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            assertEquals("12,5", ThresholdInput.formatNumber(12.5));
            assertEquals("1234567", ThresholdInput.formatNumber(1234567.0));
            return null;
        });
    }

    public void testWarningThatIsNotBeforeTheErrorIsIncoherent() {
        assertFalse(ThresholdInput.isIncoherent(List.of(limit(Side.ABOVE, ThresholdLevel.WARNING, 10),
                limit(Side.ABOVE, ThresholdLevel.ERROR, 20))));
        assertTrue(ThresholdInput.isIncoherent(List.of(limit(Side.ABOVE, ThresholdLevel.WARNING, 20),
                limit(Side.ABOVE, ThresholdLevel.ERROR, 10))));
        assertTrue("warning equal to error", ThresholdInput.isIncoherent(List.of(
                limit(Side.ABOVE, ThresholdLevel.WARNING, 10), limit(Side.ABOVE, ThresholdLevel.ERROR, 10))));
        assertFalse(ThresholdInput.isIncoherent(List.of(limit(Side.BELOW, ThresholdLevel.WARNING, 50),
                limit(Side.BELOW, ThresholdLevel.ERROR, 20))));
        assertTrue(ThresholdInput.isIncoherent(List.of(limit(Side.BELOW, ThresholdLevel.WARNING, 20),
                limit(Side.BELOW, ThresholdLevel.ERROR, 50))));
        assertTrue("equal below", ThresholdInput.isIncoherent(List.of(
                limit(Side.BELOW, ThresholdLevel.WARNING, 20), limit(Side.BELOW, ThresholdLevel.ERROR, 20))));
    }

    public void testIncoherenceNeedsBothLevelsOnTheSameSide() {
        assertFalse(ThresholdInput.isIncoherent(List.of()));
        assertFalse(ThresholdInput.isIncoherent(List.of(limit(Side.ABOVE, ThresholdLevel.WARNING, 20))));
        assertFalse(ThresholdInput.isIncoherent(List.of(limit(Side.ABOVE, ThresholdLevel.ERROR, 10))));
        assertFalse("different sides", ThresholdInput.isIncoherent(List.of(
                limit(Side.ABOVE, ThresholdLevel.WARNING, 20), limit(Side.BELOW, ThresholdLevel.ERROR, 10))));
    }

    private static Limit limit(Side side, ThresholdLevel level, double value) {
        return new Limit(side, level, value, Source.PROFILE);
    }
}
