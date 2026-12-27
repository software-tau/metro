package stau.metro.run;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.StauLocale;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.Locale;

/// The moment a run was made. [#toString()] is the form kept in snapshot files, always in English; [#toDisplayString()]
/// is the form shown to the user, in the language of the plugin, [#toShortDisplayString()] the one of a title, and
/// [#toIsoString()] the one of JSON.
public class TimeStamp {

    /// The form shown to the user, with the short name of the zone. Files written before the zone was kept in full
    /// have it too.
    @NonNls
    public static final String TIMESTAMP_FORMAT = "EEE, d MMM yyyy HH:mm:ss z";

    /// The form of the files: the offset and the id of the zone, which a short name such as CET or PST does not tell.
    @NonNls
    private static final String FILE_PATTERN = "EEE, d MMM yyyy HH:mm:ss xxx '['VV']'";

    /// The day alone, with the year only when it is another.
    @NonNls
    private static final String DAY_PATTERN = "d MMM";

    @NonNls
    private static final String DAY_PATTERN_WITH_YEAR = "d MMM yyyy";

    /// The form of a title: the day and the time, which tell two runs apart, and the year only when it is another.
    @NonNls
    private static final String SHORT_PATTERN = "d MMM HH:mm";

    @NonNls
    private static final String SHORT_PATTERN_WITH_YEAR = "d MMM yyyy HH:mm";

    /// After the pattern of a day and time, or of a time, for two runs of the same minute.
    @NonNls
    private static final String SECONDS = ":ss";

    @NonNls
    private static final String TIME_PATTERN = "HH:mm";

    @NonNls
    private static final String FILE_NAME_PATTERN = "yyyy-MM-dd-HHmm";

    private static final DateTimeFormatter FILE_FORMAT = DateTimeFormatter.ofPattern(FILE_PATTERN, Locale.ENGLISH);

    private static final DateTimeFormatter OLD_FILE_FORMAT =
            DateTimeFormatter.ofPattern(TIMESTAMP_FORMAT, Locale.ENGLISH);

    /// The earlier one first, whatever their zones are.
    public static final Comparator<TimeStamp> EARLIER_FIRST =
            Comparator.comparing(timestamp -> timestamp.moment.toInstant());

    private final ZonedDateTime moment;

    public TimeStamp() {
        moment = ZonedDateTime.now();
    }

    /// @param timestamp the form of [#toString()], or the older one with the short name of the zone
    /// @throws java.time.format.DateTimeParseException if the text is in neither form
    public TimeStamp(String timestamp) {
        moment = parse(timestamp);
    }

    private static ZonedDateTime parse(String timestamp) {
        try {
            return ZonedDateTime.parse(timestamp, FILE_FORMAT);
        } catch (DateTimeParseException e) {
            return ZonedDateTime.parse(timestamp, OLD_FILE_FORMAT);
        }
    }

    // for the tests
    TimeStamp(ZonedDateTime moment) {
        this.moment = moment;
    }

    ZonedDateTime moment() {
        return moment;
    }

    public String toString() {
        return FILE_FORMAT.format(moment);
    }

    /// The form of the machine-readable exports: ISO 8601 with the offset, to the second, such as
    /// `2026-12-04T10:15:30+01:00`. It does not depend on the language or on the locale.
    public String toIsoString() {
        return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(moment.truncatedTo(ChronoUnit.SECONDS));
    }

    /// The form of a file name, to the minute and in the order of time: `2026-12-24-1015`. It does not depend on the
    /// language or on the locale.
    public String toFileNameString() {
        return DateTimeFormatter.ofPattern(FILE_NAME_PATTERN, Locale.ENGLISH).format(moment);
    }

    public String toDisplayString() {
        return DateTimeFormatter.ofPattern(TIMESTAMP_FORMAT, StauLocale.current()).format(moment);
    }

    /// The day and the time in the language of the plugin, such as `24 Dec 10:15`, with the year if it is not this one.
    public String toShortDisplayString() {
        return toShortDisplayString(ZonedDateTime.now().getYear());
    }

    /// The short form beside that of another run: with the seconds when to the minute both would read the same, as they
    /// do when the user recalculates after a small change.
    public String toShortDisplayString(@Nullable TimeStamp beside) {
        return toShortDisplayString(ZonedDateTime.now().getYear(), beside);
    }

    /// The short form after that of an earlier run, "24 Dec 10:15 → 10:42": only the time when it is of the same day.
    public String toShortDisplayStringAfter(@NotNull TimeStamp earlier) {
        return isSameDayAs(earlier) ? toTimeString(earlier) : toShortDisplayString();
    }

    /// The time, with the seconds when to the minute it is that of the other run of the same day.
    public String toTimeString(@NotNull TimeStamp beside) {
        return format(isSameMinute(beside) ? TIME_PATTERN + SECONDS : TIME_PATTERN);
    }

    /// Whether both are of the same day, each in its own zone.
    public boolean isSameDayAs(@NotNull TimeStamp other) {
        return moment.toLocalDate().equals(other.moment.toLocalDate());
    }

    /// The day in the language of the plugin, such as `24 Dec`, with the year if it is not that of the later run it is
    /// told beside.
    public String toShortDayString(@NotNull TimeStamp later) {
        return format(moment.getYear() == later.moment.getYear() ? DAY_PATTERN : DAY_PATTERN_WITH_YEAR);
    }

    // for the tests
    String toShortDisplayString(int thisYear) {
        return toShortDisplayString(thisYear, null);
    }

    private String toShortDisplayString(int thisYear, @Nullable TimeStamp beside) {
        final String pattern = moment.getYear() == thisYear ? SHORT_PATTERN : SHORT_PATTERN_WITH_YEAR;
        return format(beside != null && isSameMinute(beside) ? pattern + SECONDS : pattern);
    }

    private boolean isSameMinute(TimeStamp other) {
        return moment.toLocalDateTime().truncatedTo(ChronoUnit.MINUTES)
                .equals(other.moment.toLocalDateTime().truncatedTo(ChronoUnit.MINUTES));
    }

    private String format(String pattern) {
        return DateTimeFormatter.ofPattern(pattern, StauLocale.current()).format(moment);
    }
}
