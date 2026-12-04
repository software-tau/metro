package stau.metro.i18n;

import junit.framework.TestCase;

import java.util.Locale;
import java.util.function.Supplier;

public class NumberTextsTest extends TestCase {

    private static <T> T in(Locale locale, Supplier<T> action) {
        return StauLocale.withOverride(locale, action);
    }

    public void testPercentagesHaveOneDecimal() {
        assertEquals("12.5%", in(Locale.ENGLISH, () -> NumberTexts.format(0.125, true)));
        assertEquals("12,5%", in(StauLocale.SPANISH, () -> NumberTexts.format(0.125, true)));
        assertEquals("33.3%", in(Locale.ENGLISH, () -> NumberTexts.format(1.0 / 3, true)));
    }

    public void testValuesHaveUpToTwoDecimals() {
        assertEquals("2.33", in(Locale.ENGLISH, () -> NumberTexts.format(7.0 / 3, false)));
        assertEquals("3", in(Locale.ENGLISH, () -> NumberTexts.formatCount(3)));
    }

    public void testAStepAddsTheDigitsItNeeds() {
        assertEquals("0.025", in(Locale.ENGLISH, () -> NumberTexts.format(0.025, false, 0.025)));
        assertEquals("0.25%", in(Locale.ENGLISH, () -> NumberTexts.format(0.0025, true, 0.0025)));
        assertEquals("1.5", in(Locale.ENGLISH, () -> NumberTexts.format(1.5, false, 0.5)));
    }

    public void testGroupingAndDeltas() {
        assertEquals("12,345", in(Locale.ENGLISH, () -> NumberTexts.format(12345, false)));
        assertEquals("12.345", in(StauLocale.SPANISH, () -> NumberTexts.format(12345, false)));
        assertEquals("+3", in(Locale.ENGLISH, () -> NumberTexts.formatDelta(3, false)));
        assertEquals("-2.5", in(Locale.ENGLISH, () -> NumberTexts.formatDelta(-2.5, false)));
        assertEquals("-2,5", in(StauLocale.SPANISH, () -> NumberTexts.formatDelta(-2.5, false)));
        assertEquals("+5 pp", in(Locale.ENGLISH, () -> NumberTexts.formatDelta(0.05, true)));
        assertEquals("0", in(Locale.ENGLISH, () -> NumberTexts.formatDelta(0, false)));
    }
}
