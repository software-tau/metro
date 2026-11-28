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
}
