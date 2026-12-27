package stau.metro.hotspots;

import junit.framework.TestCase;
import stau.metro.i18n.StauLocale;
import stau.metro.run.LeftOut;
import stau.metro.run.TimeStamp;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

public class HotSpotTrendTextsTest extends TestCase {

    private static final String CHRISTMAS = "Fri, 25 Dec 2026 10:15:00 +01:00 [Europe/Madrid]";
    private static final String BOXING_DAY = "Sat, 26 Dec 2026 09:00:00 +01:00 [Europe/Madrid]";

    private static HotSpotTrend trend(String before, int countBefore, String now, int count) {
        return new HotSpotTrend(List.of(new HotSpotTrend.Point(new TimeStamp(before), false, countBefore, 1),
                new HotSpotTrend.Point(new TimeStamp(now), true, count, 1)), Map.of());
    }

    private static void check(String english, String spanish, Supplier<String> text) {
        assertEquals(english, StauLocale.withOverride(Locale.ENGLISH, text::get));
        assertEquals(spanish, StauLocale.withOverride(StauLocale.SPANISH, text::get));
    }

    public void testTheDifferenceIsToldInWords() {
        check("12 fewer than 25 Dec", "12 menos que el 25 dic",
                () -> HotSpotTrendTexts.difference(trend(CHRISTMAS, 375, BOXING_DAY, 363)));
        check("1,200 more than 25 Dec", "1.200 más que el 25 dic",
                () -> HotSpotTrendTexts.difference(trend(CHRISTMAS, 1, BOXING_DAY, 1201)));
        check("The same as 25 Dec", "Los mismos que el 25 dic",
                () -> HotSpotTrendTexts.difference(trend(CHRISTMAS, 5, BOXING_DAY, 5)));
    }

    public void testARunOfTheSameDayIsToldByItsTime() {
        final String later = "Fri, 25 Dec 2026 12:40:10 +01:00 [Europe/Madrid]";
        check("2 fewer than at 10:15", "2 menos que a las 10:15",
                () -> HotSpotTrendTexts.difference(trend(CHRISTMAS, 5, later, 3)));
        final String sameMinute = "Fri, 25 Dec 2026 10:15:40 +01:00 [Europe/Madrid]";
        check("2 fewer than at 10:15:00", "2 menos que a las 10:15:00",
                () -> HotSpotTrendTexts.difference(trend(CHRISTMAS, 5, sameMinute, 3)));
    }

    public void testARunOfAnotherYearIsToldWithIt() {
        check("2 fewer than 25 Dec 2026", "2 menos que el 25 dic 2026", () -> HotSpotTrendTexts.difference(
                trend(CHRISTMAS, 5, "Mon, 4 Jan 2027 12:00:00 +01:00 [Europe/Madrid]", 3)));
    }

    public void testTheExplanationSaysTheRangeAndTheRunsLeftOut() {
        final HotSpotTrend trend = new HotSpotTrend(trend(CHRISTMAS, 375, BOXING_DAY, 363).points(),
                Map.of(LeftOut.OTHER_VERSION, 3, LeftOut.OTHER_METRICS, 1));
        assertEquals(List.of("Hot spots of the last 2 runs of this scope and profile: between 363 and 375.",
                        "All the runs use the current thresholds and accepted values.",
                        "Runs left out: another version of the plugin (3), other or failed metrics (1)"),
                StauLocale.withOverride(Locale.ENGLISH, () -> HotSpotTrendTexts.explanation(trend)));
        assertEquals("Hot spots of the last 2 runs of this scope and profile: 5 in all of them.",
                StauLocale.withOverride(Locale.ENGLISH,
                        () -> HotSpotTrendTexts.explanation(trend(CHRISTMAS, 5, BOXING_DAY, 5))).get(0));
    }

    public void testWhenEveryEarlierRunIsLeftOutItSaysWhyAndUntilWhen() {
        final HotSpotTrend alone = new HotSpotTrend(
                List.of(new HotSpotTrend.Point(new TimeStamp(CHRISTMAS), true, 5, 1)),
                Map.of(LeftOut.OTHER_EXCLUDED_CODE, 4, LeftOut.OTHER_OPTIONS, 1));
        assertTrue(alone.hasOnlyRunsLeftOut());
        assertEquals(List.of("Runs left out: another list of excluded code (4), other measurement options (1)",
                        "The difference is back once there is another run measured as this one."),
                StauLocale.withOverride(Locale.ENGLISH, () -> HotSpotTrendTexts.notComparable(alone)));
        assertEquals("Ejecuciones que quedan fuera: otra lista de código excluido (4), otras opciones de medición (1)",
                StauLocale.withOverride(StauLocale.SPANISH, () -> HotSpotTrendTexts.notComparable(alone)).get(0));
        // the results of a tab opened before the others are the first ones, and nothing is wrong with that
        assertFalse(new HotSpotTrend(alone.points(), Map.of(LeftOut.LATER, 2)).hasOnlyRunsLeftOut());
    }

    public void testWithoutARunBeforeThereIsNoDifference() {
        final HotSpotTrend alone = new HotSpotTrend(
                List.of(new HotSpotTrend.Point(new TimeStamp(CHRISTMAS), true, 5, 1)), Map.of());
        assertFalse(alone.isComparable());
        assertNull(alone.previous());
        try {
            HotSpotTrendTexts.difference(alone);
            fail();
        } catch (IllegalArgumentException expected) {
            // nothing to compare with
        }
    }
}
