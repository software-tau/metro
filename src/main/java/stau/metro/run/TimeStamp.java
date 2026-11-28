package stau.metro.run;

import org.jetbrains.annotations.NonNls;
import stau.metro.i18n.StauLocale;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/// The moment a run was made. [#toString()] is the form kept in snapshot files, always in English; [#toDisplayString()]
/// is the form shown to the user, in the language of the plugin.
public class TimeStamp {

    /// The form shown to the user, with the short name of the zone. Files written before the zone was kept in full
    /// have it too.
    @NonNls
    public static final String TIMESTAMP_FORMAT = "EEE, d MMM yyyy HH:mm:ss z";

    /// The form of the files: the offset and the id of the zone, which a short name such as CET or PST does not tell.
    @NonNls
    private static final String FILE_PATTERN = "EEE, d MMM yyyy HH:mm:ss xxx '['VV']'";

    private static final DateTimeFormatter FILE_FORMAT = DateTimeFormatter.ofPattern(FILE_PATTERN, Locale.ENGLISH);

    private static final DateTimeFormatter OLD_FILE_FORMAT =
            DateTimeFormatter.ofPattern(TIMESTAMP_FORMAT, Locale.ENGLISH);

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

    public String toDisplayString() {
        return DateTimeFormatter.ofPattern(TIMESTAMP_FORMAT, StauLocale.current()).format(moment);
    }
}
