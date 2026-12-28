package stau.metro.catalog;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetricHelpBundle;

/// A note that the help of several concepts shows, written once in [MetricHelpBundle]: a concept asks for it in the
/// `notes` attribute of the catalog instead of repeating it in its own texts. All the notes are about Kotlin code, so
/// the help shows them with what the concept says of Kotlin.
public enum SharedNote {

    /// What the initialization of a Kotlin class (`<init>`) is made of.
    KOTLIN_INIT("kotlin-init", "help.kotlin.init"),

    /// The class row of the top-level functions and properties of a Kotlin file.
    KOTLIN_FILE_CLASS("kotlin-file-class", "help.kotlin.file-class"),

    /// That class row has no value for the metric.
    KOTLIN_NO_FILE_CLASS("kotlin-no-file-class", "help.kotlin.no-file-class"),

    /// The options that make the Kotlin scripts count.
    KOTLIN_SCRIPTS("kotlin-scripts", "help.kotlin.scripts");

    private final @NonNls String id;
    private final @NonNls String textKey;

    SharedNote(@NonNls String id, @NonNls String textKey) {
        this.id = id;
        this.textKey = textKey;
    }

    /// The name of the note in the `notes` attribute of the catalog.
    public @NotNull @NonNls String id() {
        return id;
    }

    public @NotNull @NonNls String textKey() {
        return textKey;
    }

    /// The note in the language of the plugin, as trusted HTML of the help bundle.
    public @Nullable @Nls String text() {
        return MetricHelpBundle.find(textKey);
    }

    /// The note of that name, or `null` if there is none.
    public static @Nullable SharedNote of(@NotNull @NonNls String id) {
        for (SharedNote note : values()) {
            if (note.id.equals(id)) {
                return note;
            }
        }
        return null;
    }
}
