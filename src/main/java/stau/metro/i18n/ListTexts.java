package stau.metro.i18n;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/// Lists within a sentence.
public final class ListTexts {

    private ListTexts() {
    }

    /// @param parts one or more, in the language of the plugin
    /// @return "A", "A and B" or "A, B and C", in the language of the plugin
    public static @NotNull @Nls String enumerate(@NotNull List<String> parts) {
        return parts.size() == 1 ? parts.getFirst()
                : MetroBundle.message("text.list.and", allButLast(parts), parts.getLast());
    }

    /// The same in English, whatever the language of the plugin is.
    ///
    /// @param parts one or more, in English
    public static @NotNull @NonNls String enumerateInEnglish(@NotNull List<@NonNls String> parts) {
        return parts.size() == 1 ? parts.getFirst()
                : MetroBundle.english("text.list.and", allButLast(parts), parts.getLast());
    }

    private static String allButLast(List<String> parts) {
        return String.join(", ", parts.subList(0, parts.size() - 1));
    }
}
