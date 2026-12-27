package stau.metro.run;

import junit.framework.TestCase;
import stau.metro.i18n.StauLocale;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;

public class TimeStampTest extends TestCase {

    // Noon UTC: the same day in every time zone the tests may run in
    private static final String SATURDAY = "Sat, 14 Nov 2026 12:00:00 UTC";

    // U-13: the files keep the English format; the window shows the date in the language of the plugin
    public void testTheDisplayedDateFollowsThePluginLanguageAndTheFileFormatDoesNot() {
        final TimeStamp timestamp = new TimeStamp(SATURDAY);

        final String spanish = StauLocale.withOverride(StauLocale.SPANISH, timestamp::toDisplayString);
        assertTrue(spanish, spanish.startsWith("sáb, 14 nov 2026 "));
        final String english = StauLocale.withOverride(Locale.ENGLISH, timestamp::toDisplayString);
        assertTrue(english, english.startsWith("Sat, 14 Nov 2026 "));

        final String file = StauLocale.withOverride(StauLocale.SPANISH, timestamp::toString);
        assertTrue(file, file.startsWith("Sat, 14 Nov 2026 "));
        assertEquals(file, new TimeStamp(file).toString());
    }

    // The JSON export: ISO 8601 with the offset, to the second, in every language
    public void testTheIsoFormIsTheSameInEveryLanguage() {
        final ZonedDateTime moment = ZonedDateTime.of(2026, 12, 4, 10, 15, 30, 123_000_000, ZoneId.of("Europe/Madrid"));
        final TimeStamp timestamp = new TimeStamp(moment);

        assertEquals("2026-12-04T10:15:30+01:00", StauLocale.withOverride(Locale.ENGLISH, timestamp::toIsoString));
        assertEquals("2026-12-04T10:15:30+01:00", StauLocale.withOverride(StauLocale.SPANISH, timestamp::toIsoString));
        assertEquals("2026-07-04T10:15:30+02:00", new TimeStamp(moment.withMonth(7)).toIsoString());
    }

    // The form of the files keeps the zone: a short name such as CET or PST is ambiguous
    public void testTheInstantAndTheZoneSurviveWritingAndReading() {
        for (String zone : List.of("Europe/Madrid", "America/Los_Angeles", "UTC")) {
            for (int month : List.of(1, 7)) {
                final ZonedDateTime moment = ZonedDateTime.of(2026, month, 14, 12, 0, 0, 0, ZoneId.of(zone));

                final ZonedDateTime back = new TimeStamp(new TimeStamp(moment).toString()).moment();

                assertEquals(zone + " " + month, moment.toInstant(), back.toInstant());
                assertEquals(zone + " " + month, moment.getZone(), back.getZone());
            }
        }
    }

    // Snapshots written before the zone was kept are still read
    public void testTheOldFormWithAShortZoneNameIsStillRead() {
        final ZonedDateTime back = new TimeStamp(SATURDAY).moment();

        assertEquals(ZonedDateTime.of(2026, 11, 14, 12, 0, 0, 0, ZoneId.of("UTC")).toInstant(), back.toInstant());
    }

    // RES-09: the form of the titles tells two runs apart in little room
    public void testTheShortFormHasTheYearOnlyWhenItIsAnother() {
        final TimeStamp timestamp = new TimeStamp(ZonedDateTime.of(2026, 11, 4, 9, 5, 30, 0, ZoneId.of("Europe/Madrid")));

        assertEquals("4 Nov 09:05",
                StauLocale.withOverride(Locale.ENGLISH, () -> timestamp.toShortDisplayString(2026)));
        assertEquals("4 nov 09:05",
                StauLocale.withOverride(StauLocale.SPANISH, () -> timestamp.toShortDisplayString(2026)));
        assertEquals("4 Nov 2026 09:05",
                StauLocale.withOverride(Locale.ENGLISH, () -> timestamp.toShortDisplayString(2027)));
    }

    // Two runs of the same minute, as when the user recalculates after a change, would read as the same run
    public void testTheShortFormsOfTwoRunsTellThemApart() {
        final ZonedDateTime moment = ZonedDateTime.of(2020, 11, 4, 9, 5, 30, 0, ZoneId.of("Europe/Madrid"));
        final TimeStamp first = new TimeStamp(moment);

        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final TimeStamp sameMinute = new TimeStamp(moment.plusSeconds(20));
            assertEquals("4 Nov 2020 09:05:30", first.toShortDisplayString(sameMinute));
            assertEquals("09:05:50", sameMinute.toShortDisplayStringAfter(first));

            final TimeStamp sameDay = new TimeStamp(moment.plusHours(2));
            assertEquals("4 Nov 2020 09:05", first.toShortDisplayString(sameDay));
            assertEquals("11:05", sameDay.toShortDisplayStringAfter(first));

            final TimeStamp nextDay = new TimeStamp(moment.plusDays(1));
            assertEquals("4 Nov 2020 09:05", first.toShortDisplayString(nextDay));
            assertEquals("5 Nov 2020 09:05", nextDay.toShortDisplayStringAfter(first));
            assertEquals("4 Nov 2020 09:05", first.toShortDisplayString(null));
            return null;
        });
    }

    // A run is told beside a later one by its day, or by its time when both are of the same day
    public void testTheDayAloneHasTheYearOnlyWhenItIsAnother() {
        final ZonedDateTime moment = ZonedDateTime.of(2026, 12, 25, 9, 5, 30, 0, ZoneId.of("Europe/Madrid"));
        final TimeStamp run = new TimeStamp(moment);
        final TimeStamp nextDay = new TimeStamp(moment.plusDays(1));
        final TimeStamp nextYear = new TimeStamp(moment.plusDays(10));

        assertEquals("25 Dec", StauLocale.withOverride(Locale.ENGLISH, () -> run.toShortDayString(nextDay)));
        assertEquals("25 dic", StauLocale.withOverride(StauLocale.SPANISH, () -> run.toShortDayString(nextDay)));
        assertEquals("25 Dec 2026", StauLocale.withOverride(Locale.ENGLISH, () -> run.toShortDayString(nextYear)));
        assertFalse(run.isSameDayAs(nextDay));

        final TimeStamp sameMinute = new TimeStamp(moment.plusSeconds(20));
        final TimeStamp sameDay = new TimeStamp(moment.plusHours(2));
        assertTrue(run.isSameDayAs(sameDay));
        assertEquals("09:05", run.toTimeString(sameDay));
        assertEquals("09:05:30", run.toTimeString(sameMinute));
    }
}
