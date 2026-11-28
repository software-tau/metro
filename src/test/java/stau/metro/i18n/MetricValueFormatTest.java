package stau.metro.i18n;

import junit.framework.TestCase;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;

import java.text.NumberFormat;
import java.util.Locale;

public class MetricValueFormatTest extends TestCase {

    public void testFractionalScoreKeepsDecimals() {
        final NumberFormat expected = NumberFormat.getNumberInstance(Locale.ENGLISH);
        expected.setMinimumFractionDigits(2);
        expected.setMaximumFractionDigits(2);
        assertEquals(expected.format(0.05), MetricValueFormat.format(MethodMetrics.HALSTEAD_BUGS, 0.05));
    }

    public void testIntegralScoreHasNoDecimals() {
        assertEquals("3", MetricValueFormat.format(MethodMetrics.NUM_PARAMETERS, 3.0));
    }

    public void testEnglishSeparators() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("1,234", MetricValueFormat.format(MethodMetrics.NUM_PARAMETERS, 1234.0));
            assertEquals("1,234.50", MetricValueFormat.format(MethodMetrics.HALSTEAD_BUGS, 1234.5));
            return null;
        });
    }

    public void testSpanishSeparators() {
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            assertEquals("1.234", MetricValueFormat.format(MethodMetrics.NUM_PARAMETERS, 1234.0));
            assertEquals("1.234,50", MetricValueFormat.format(MethodMetrics.HALSTEAD_BUGS, 1234.5));
            return null;
        });
    }

    public void testSwitchingOverrideChangesFormatInSameProcess() {
        final String english = StauLocale.withOverride(Locale.ENGLISH,
                () -> MetricValueFormat.format(MethodMetrics.HALSTEAD_BUGS, 0.5));
        final String spanish = StauLocale.withOverride(StauLocale.SPANISH,
                () -> MetricValueFormat.format(MethodMetrics.HALSTEAD_BUGS, 0.5));
        assertEquals("0.50", english);
        assertEquals("0,50", spanish);
    }

    public void testRatioUsesPluginLanguage() {
        assertEquals("50.00%", StauLocale.withOverride(Locale.ENGLISH,
                () -> MetricValueFormat.format(ClassMetrics.COMMENT_RATIO, 0.5)));
        assertEquals("50,00%", StauLocale.withOverride(StauLocale.SPANISH,
                () -> MetricValueFormat.format(ClassMetrics.COMMENT_RATIO, 0.5)));
    }

    public void testNonFiniteValuesAreShownAsSuch() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("\u221E", MetricValueFormat.format(MethodMetrics.HALSTEAD_BUGS, Double.POSITIVE_INFINITY));
            assertEquals("-\u221E", MetricValueFormat.format(MethodMetrics.NUM_PARAMETERS, Double.NEGATIVE_INFINITY));
            assertEquals("NaN", MetricValueFormat.format(MethodMetrics.NUM_PARAMETERS, Double.NaN));
            assertEquals("NaN", MetricValueFormat.format(ClassMetrics.COMMENT_RATIO, Double.NaN, true));
            return null;
        });
    }
}
