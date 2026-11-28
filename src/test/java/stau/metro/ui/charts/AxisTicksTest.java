package stau.metro.ui.charts;

import junit.framework.TestCase;
import stau.metro.i18n.StauLocale;

import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

public class AxisTicksTest extends TestCase {

    private static <T> T in(Locale locale, Supplier<T> action) {
        return StauLocale.withOverride(locale, action);
    }

    public void testNiceSteps() {
        assertEquals(0.5, AxisTicks.niceStep(0.37, false), 1e-12);
        assertEquals(2.5, AxisTicks.niceStep(2.1, false), 1e-12);
        assertEquals(5.0, AxisTicks.niceStep(2.1, true), 1e-12);
        assertEquals(1.0, AxisTicks.niceStep(0.3, true), 1e-12);
        assertEquals(0.25, AxisTicks.niceStep(0.25, false), 1e-12);
        assertEquals(100.0, AxisTicks.niceStep(100, false), 1e-12);
        assertEquals(1.0, AxisTicks.niceStep(0, false), 1e-12);
    }

    public void testTicksCoverTheRangeWithRoundValues() {
        final AxisTicks.Ticks ticks = in(Locale.ENGLISH, () -> AxisTicks.of(0, 37, 8, true, false));

        assertEquals(List.of(0.0, 5.0, 10.0, 15.0, 20.0, 25.0, 30.0, 35.0), ticks.values());
        assertEquals(List.of("0", "5", "10", "15", "20", "25", "30", "35"), ticks.labels());
    }

    public void testSpanishLabelsUseDecimalComma() {
        final AxisTicks.Ticks ticks = in(StauLocale.SPANISH, () -> AxisTicks.of(0, 1, 4, false, false));

        assertEquals(List.of("0", "0,25", "0,5", "0,75", "1"), ticks.labels());
    }

    public void testRatiosArePercentages() {
        final AxisTicks.Ticks ticks = in(Locale.ENGLISH, () -> AxisTicks.of(0, 1, 2, false, true));

        assertEquals(List.of("0%", "50%", "100%"), ticks.labels());
        assertEquals("12.5%", in(Locale.ENGLISH, () -> AxisTicks.format(0.125, true)));
        assertEquals("12,5%", in(StauLocale.SPANISH, () -> AxisTicks.format(0.125, true)));
    }

    public void testTicksUseEnoughDigitsForTheStep() {
        final AxisTicks.Ticks ticks = in(Locale.ENGLISH, () -> AxisTicks.of(0, 0.1, 4, false, false));

        assertEquals(List.of("0", "0.025", "0.05", "0.075", "0.1"), ticks.labels());
    }

    public void testPercentTicksUseEnoughDigitsForTheStep() {
        final AxisTicks.Ticks ticks = in(Locale.ENGLISH, () -> AxisTicks.of(0, 0.01, 4, false, true));

        assertEquals(List.of("0%", "0.25%", "0.5%", "0.75%", "1%"), ticks.labels());
    }

    public void testSingleValue() {
        assertEquals(List.of(7.0), in(Locale.ENGLISH, () -> AxisTicks.of(7, 7, 8, true, false)).values());
    }

    public void testGroupingAndDeltas() {
        assertEquals("12,345", in(Locale.ENGLISH, () -> AxisTicks.format(12345, false)));
        assertEquals("12.345", in(StauLocale.SPANISH, () -> AxisTicks.format(12345, false)));
        assertEquals("+3", in(Locale.ENGLISH, () -> AxisTicks.formatDelta(3, false)));
        assertEquals("-2.5", in(Locale.ENGLISH, () -> AxisTicks.formatDelta(-2.5, false)));
        assertEquals("-2,5", in(StauLocale.SPANISH, () -> AxisTicks.formatDelta(-2.5, false)));
        assertEquals("+5 pp", in(Locale.ENGLISH, () -> AxisTicks.formatDelta(0.05, true)));
        assertEquals("0", in(Locale.ENGLISH, () -> AxisTicks.formatDelta(0, false)));
    }
}
