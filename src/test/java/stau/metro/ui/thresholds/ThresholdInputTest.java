package stau.metro.ui.thresholds;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.i18n.NumberTexts;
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
            assertEquals(1.0, ThresholdInput.parse("1.000"), 0.0);
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            assertEquals(12.5, ThresholdInput.parse("12,5"), 0.0);
            assertNull(ThresholdInput.parse("1.000"));
            return null;
        });
    }

    public void testParseAcceptsBothDecimalSeparatorsInBothLanguages() {
        for (Locale locale : new Locale[]{Locale.ENGLISH, StauLocale.SPANISH}) {
            StauLocale.withOverride(locale, () -> {
                assertEquals(locale.toString(), 3.5, ThresholdInput.parse("3.5"), 0.0);
                assertEquals(locale.toString(), 3.5, ThresholdInput.parse("3,5"), 0.0);
                assertEquals(locale.toString(), -3.5, ThresholdInput.parse("-3,5"), 0.0);
                assertEquals(locale.toString(), 0.5, ThresholdInput.parse(".5"), 0.0);
                assertEquals(locale.toString(), 3.0, ThresholdInput.parse("3."), 0.0);
                assertEquals(locale.toString(), 12.25, ThresholdInput.parse("12,25"), 0.0);
                // A leading zero cannot start a group, so there is no doubt
                assertEquals(locale.toString(), 0.125, ThresholdInput.parse("0.125"), 0.0);
                assertEquals(locale.toString(), 0.125, ThresholdInput.parse("0,125"), 0.0);
                // More than three digits before the separator cannot be a group either
                assertEquals(locale.toString(), 1234.567, ThresholdInput.parse("1234,567"), 0.0);
                return null;
            });
        }
    }

    public void testParseRejectsGroupingSeparatorsAndAmbiguousTexts() {
        for (Locale locale : new Locale[]{Locale.ENGLISH, StauLocale.SPANISH}) {
            StauLocale.withOverride(locale, () -> {
                for (String text : new String[]{"1,000.5", "1.000,5", "1.000.000", "1,000,000", "1.2.3", "1,2,3",
                        "1,,5", "-", ",", "."}) {
                    assertNull(locale + " " + text, ThresholdInput.parse(text));
                }
                return null;
            });
        }
        // The grouping separator of each language followed by three digits reads as a thousand, not as a decimal
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertNull(ThresholdInput.parse("12,345"));
            assertEquals(12.345, ThresholdInput.parse("12.345"), 0.0);
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            assertNull(ThresholdInput.parse("12.345"));
            assertEquals(12.345, ThresholdInput.parse("12,345"), 0.0);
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

    // "1,000" is a number: the message says what is wrong with it
    public void testInvalidKeyTellsAThousandsSeparatorFromATextThatIsNoNumber() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            for (String text : new String[]{"1,000", " 12,345 ", "1,000,000", "1,000.5"}) {
                assertEquals(text, "threshold.editor.invalid.grouped",
                        ThresholdInput.invalidKey(ClassMetrics.LINES_OF_CODE, text));
            }
            for (String text : new String[]{"1,,000", "1.2.3", "1 000", ""}) {
                assertEquals(text, "threshold.editor.invalid.number",
                        ThresholdInput.invalidKey(ClassMetrics.LINES_OF_CODE, text));
            }
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            assertEquals("threshold.editor.invalid.grouped",
                    ThresholdInput.invalidKey(ClassMetrics.LINES_OF_CODE, "1.000"));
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

    // As the plugin writes it in either language, or as it is typed
    public void testAPercentageIsReadWithOrWithoutItsSign() {
        for (Locale locale : new Locale[]{Locale.ENGLISH, StauLocale.SPANISH}) {
            StauLocale.withOverride(locale, () -> {
                for (String text : new String[]{"33,5", "33.5", "33,5%", "33.5%", "33,5 %", "33,5\u00A0%",
                        "33,5\u202F%", "  33,5 % ", "\u00A033,5 %", NumberTexts.format(0.335, true),
                        // pasted with its sign, and the sign deleted, since the editor shows one after the field
                        NumberTexts.format(0.335, true).replace("%", ""), "33,5\u00A0"}) {
                    assertEquals(locale + " " + text, 33.5,
                            ThresholdInput.parseAllowed(ClassMetrics.COMMENT_RATIO, text), 0.0);
                    // the sign is a mistake in a metric that is no percentage
                    assertEquals(locale + " " + text, text.contains("%"),
                            ThresholdInput.parseAllowed(ClassMetrics.DEPTH_OF_INHERITANCE, text) == null);
                }
                for (String text : new String[]{"%", " %", "%33", "33%%", "33 % 5", "-1 %"}) {
                    assertNull(locale + " " + text, ThresholdInput.parseAllowed(ClassMetrics.COMMENT_RATIO, text));
                }
                assertEquals("threshold.editor.invalid.ratio",
                        ThresholdInput.invalidKey(ClassMetrics.COMMENT_RATIO, "-1 %"));
                assertEquals("threshold.editor.invalid.grouped",
                        ThresholdInput.invalidKey(ClassMetrics.COMMENT_RATIO, "1.000,5 %"));
                assertEquals("threshold.editor.invalid.number",
                        ThresholdInput.invalidKey(ClassMetrics.COMMENT_RATIO, "%"));
                return null;
            });
        }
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

    private static Incoherence incoherence(Limit... limits) {
        return ThresholdInput.incoherence(List.of(limits));
    }

    public void testWarningThatIsNotBeforeTheErrorIsIncoherent() {
        assertNull(incoherence(limit(Side.ABOVE, ThresholdLevel.WARNING, 10),
                limit(Side.ABOVE, ThresholdLevel.ERROR, 20)));
        assertEquals(Incoherence.ABOVE_ERROR_NOT_ABOVE_WARNING, incoherence(
                limit(Side.ABOVE, ThresholdLevel.WARNING, 20), limit(Side.ABOVE, ThresholdLevel.ERROR, 10)));
        assertEquals("warning equal to error", Incoherence.ABOVE_ERROR_NOT_ABOVE_WARNING, incoherence(
                limit(Side.ABOVE, ThresholdLevel.WARNING, 10), limit(Side.ABOVE, ThresholdLevel.ERROR, 10)));
        assertNull(incoherence(limit(Side.BELOW, ThresholdLevel.WARNING, 50),
                limit(Side.BELOW, ThresholdLevel.ERROR, 20)));
        assertEquals(Incoherence.BELOW_ERROR_NOT_BELOW_WARNING, incoherence(
                limit(Side.BELOW, ThresholdLevel.WARNING, 20), limit(Side.BELOW, ThresholdLevel.ERROR, 50)));
        assertEquals("equal below", Incoherence.BELOW_ERROR_NOT_BELOW_WARNING, incoherence(
                limit(Side.BELOW, ThresholdLevel.WARNING, 20), limit(Side.BELOW, ThresholdLevel.ERROR, 20)));
    }

    public void testIncoherenceNeedsBothLevelsOnTheSameSide() {
        assertNull(ThresholdInput.incoherence(List.of()));
        assertNull(incoherence(limit(Side.ABOVE, ThresholdLevel.WARNING, 20)));
        assertNull(incoherence(limit(Side.ABOVE, ThresholdLevel.ERROR, 10)));
        assertNull("different sides, apart", incoherence(
                limit(Side.ABOVE, ThresholdLevel.WARNING, 20), limit(Side.BELOW, ThresholdLevel.ERROR, 10)));
    }

    // MTR-44: a limit above and a limit below that overlap flag every value, whatever their levels
    public void testAboveAndBelowLimitsThatOverlapFlagEveryValue() {
        assertEquals("warning above 10, error below 20", Incoherence.EVERY_VALUE_FLAGGED, incoherence(
                limit(Side.ABOVE, ThresholdLevel.WARNING, 10), limit(Side.BELOW, ThresholdLevel.ERROR, 20)));
        assertEquals("error above 10, warning below 20", Incoherence.EVERY_VALUE_FLAGGED, incoherence(
                limit(Side.ABOVE, ThresholdLevel.ERROR, 10), limit(Side.BELOW, ThresholdLevel.WARNING, 20)));
        assertEquals("warning on both sides", Incoherence.EVERY_VALUE_FLAGGED, incoherence(
                limit(Side.ABOVE, ThresholdLevel.WARNING, 10), limit(Side.BELOW, ThresholdLevel.WARNING, 20)));
        assertEquals("error on both sides", Incoherence.EVERY_VALUE_FLAGGED, incoherence(
                limit(Side.ABOVE, ThresholdLevel.ERROR, 10), limit(Side.BELOW, ThresholdLevel.ERROR, 20)));
        // Only the closest limits matter
        assertEquals(Incoherence.EVERY_VALUE_FLAGGED, incoherence(
                limit(Side.ABOVE, ThresholdLevel.WARNING, 50), limit(Side.ABOVE, ThresholdLevel.ERROR, 100),
                limit(Side.BELOW, ThresholdLevel.WARNING, 60), limit(Side.BELOW, ThresholdLevel.ERROR, 5)));
    }

    public void testAboveAndBelowLimitsThatLeaveARangeUnflaggedAreCoherent() {
        assertNull(incoherence(limit(Side.ABOVE, ThresholdLevel.WARNING, 20), limit(Side.BELOW, ThresholdLevel.ERROR, 10)));
        assertNull("they touch: the value itself is not flagged", incoherence(
                limit(Side.ABOVE, ThresholdLevel.WARNING, 10), limit(Side.BELOW, ThresholdLevel.ERROR, 10)));
        assertNull(incoherence(
                limit(Side.ABOVE, ThresholdLevel.WARNING, 50), limit(Side.ABOVE, ThresholdLevel.ERROR, 100),
                limit(Side.BELOW, ThresholdLevel.WARNING, 20), limit(Side.BELOW, ThresholdLevel.ERROR, 5)));
    }

    public void testEachIncoherenceHasAMessageInBothLanguages() {
        for (Incoherence incoherence : Incoherence.values()) {
            for (Locale locale : new Locale[]{Locale.ENGLISH, StauLocale.SPANISH}) {
                StauLocale.withOverride(locale, () -> {
                    assertFalse(incoherence.message(), incoherence.message().isBlank());
                    return null;
                });
            }
        }
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertTrue(Incoherence.EVERY_VALUE_FLAGGED.message().contains("Every value"));
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            assertTrue(Incoherence.EVERY_VALUE_FLAGGED.message().contains("Todos los valores"));
            return null;
        });
    }

    private static Limit limit(Side side, ThresholdLevel level, double value) {
        return new Limit(side, level, value, Source.PROFILE);
    }
}
