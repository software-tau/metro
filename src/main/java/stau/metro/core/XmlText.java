package stau.metro.core;

import org.jetbrains.annotations.NotNull;

import java.util.regex.Pattern;

/// Text that XML 1.0 can hold. A character that it does not allow, not even escaped, makes the platform refuse to save
/// a whole file, or a parser to read it: a text pasted from another program, or a name between backticks in Kotlin, can
/// have one.
public final class XmlText {

    // What is not a Char of XML 1.0: the control characters but tab and line ends, a surrogate without its pair, and
    // U+FFFE and U+FFFF
    private static final Pattern NOT_ALLOWED =
            Pattern.compile("[^\\t\\n\\r\\x{20}-\\x{D7FF}\\x{E000}-\\x{FFFD}\\x{10000}-\\x{10FFFF}]");

    private XmlText() {
    }

    /// Whether XML can hold the text as it is.
    public static boolean isAllowed(@NotNull String text) {
        return !NOT_ALLOWED.matcher(text).find();
    }

    /// The text with the replacement character, U+FFFD, for each character that XML does not allow: for a name, which
    /// has to show that something was there.
    public static @NotNull String of(@NotNull String text) {
        return NOT_ALLOWED.matcher(text).replaceAll("\uFFFD");
    }

    /// The text with a space for each character that XML does not allow: for what a person writes, where such a
    /// character separates words, if it does anything.
    public static @NotNull String spaced(@NotNull String text) {
        return NOT_ALLOWED.matcher(text).replaceAll(" ");
    }
}
