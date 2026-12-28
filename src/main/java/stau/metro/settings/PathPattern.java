package stau.metro.settings;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.XmlText;
import stau.metro.i18n.MetroBundle;

import java.util.Arrays;
import java.util.regex.Pattern;

/// A path of the list of code that is not measured ([ExcludedCode]), compiled: what follows the project directory, with
/// `/` between the names. `*` stands for any characters of a name, none too, and `**`, alone between slashes, for any
/// directories, none too. It covers the file or the directory it names and, of a directory, everything below it:
/// `src/legacy`, `src/legacy/` and `src/legacy/**` say the same.
///
/// Upper and lower case are always different, whatever the file system, so that a file is measured or not on every
/// machine alike. A path may start with `..`, for a module outside the project directory; only `**` stands for those
/// `..`, so that `**/generated` is found there too. Everything else is taken literally, `?`, `[` and `!` too.
///
/// A match compares names, without regular expressions: its time does not explode with any pattern.
final class PathPattern {

    static final String SEPARATOR = "/";
    static final String PARENT = "..";
    private static final String CURRENT = ".";
    private static final String ANY_DIRECTORIES = "**";
    private static final Pattern DRIVE = Pattern.compile("[A-Za-z]:.*");

    /// Why a text is not a pattern.
    enum Problem {
        BLANK("settings.excluded.invalid.blank"),
        ABSOLUTE("settings.excluded.invalid.absolute"),
        BACKSLASH("settings.excluded.invalid.backslash"),
        CHARACTER("settings.excluded.invalid.character"),
        NAME("settings.excluded.invalid.name"),
        ASTERISKS("settings.excluded.invalid.asterisks"),
        PROJECT("settings.excluded.invalid.project");

        private final String key;

        Problem(@NotNull String key) {
            this.key = key;
        }

        @NotNull String message() {
            return MetroBundle.message(key);
        }
    }

    // Those written and ANY_DIRECTORIES, for what is below a directory
    private final String[] names;

    private PathPattern(String[] names) {
        this.names = names;
    }

    /// What keeps the text from being a pattern, `null` if it is one.
    static @Nullable Problem problemOf(@NotNull String text) {
        final String path = normalize(text);
        if (path.isEmpty()) {
            return text.isBlank() ? Problem.BLANK : Problem.PROJECT;
        }
        if (path.startsWith(SEPARATOR) || DRIVE.matcher(path).matches()) {
            return Problem.ABSOLUTE;
        }
        if (path.contains("\\")) {
            return Problem.BACKSLASH;
        }
        // the file of the project could not be saved with it
        if (!XmlText.isAllowed(path)) {
            return Problem.CHARACTER;
        }
        boolean named = false;
        for (String name : split(path)) {
            if (name.isEmpty() || name.equals(CURRENT) || named && name.equals(PARENT)) {
                return Problem.NAME;
            }
            if (name.contains(ANY_DIRECTORIES) && !name.equals(ANY_DIRECTORIES)) {
                return Problem.ASTERISKS;
            }
            named |= !name.equals(PARENT);
        }
        // ".." alone would leave out the directory that contains the project
        return named ? null : Problem.PROJECT;
    }

    /// @param text one without a [#problemOf]
    static @NotNull PathPattern of(@NotNull String text) {
        final String[] written = split(normalize(text));
        final String[] names = Arrays.copyOf(written, written.length + 1);
        names[written.length] = ANY_DIRECTORIES;
        return new PathPattern(names);
    }

    /// The names of a path, or of a pattern.
    static @NotNull String[] split(@NotNull String path) {
        return path.split(SEPARATOR, -1);
    }

    /// The text without what does not change its meaning: the spaces around it, `./` before it and a slash after it.
    static @NotNull String normalize(@NotNull String text) {
        String path = text.strip();
        while (path.startsWith(CURRENT + SEPARATOR)) {
            path = path.substring(CURRENT.length() + SEPARATOR.length());
        }
        if (path.equals(CURRENT)) {
            return "";
        }
        return path.length() > 1 && path.endsWith(SEPARATOR) ? path.substring(0, path.length() - 1) : path;
    }

    /// Whether the pattern says just this file or directory, and so covers nothing outside it.
    ///
    /// @param path the names of its path from the project directory ([#split])
    boolean isOf(@NotNull String[] path) {
        int length = names.length;
        while (length > 0 && names[length - 1].equals(ANY_DIRECTORIES)) {
            length--;
        }
        return Arrays.equals(names, 0, length, path, 0, path.length);
    }

    /// Whether the pattern covers the file or directory: itself, or a directory that contains it.
    ///
    /// @param path the names of its path from the project directory ([#split])
    boolean covers(@NotNull String[] path) {
        // The last ANY_DIRECTORIES found, and the first name of the path after those it stands for: on a difference it
        // stands for one more. Going back to an earlier one could not find anything else
        int retryPattern = -1;
        int retryPath = -1;
        int next = 0;
        int position = 0;
        while (position < path.length) {
            if (next < names.length && names[next].equals(ANY_DIRECTORIES)) {
                next++;
                retryPattern = next;
                retryPath = position;
            } else if (next < names.length && isName(names[next], path[position])) {
                next++;
                position++;
            } else if (retryPattern >= 0) {
                next = retryPattern;
                retryPath++;
                position = retryPath;
            } else {
                return false;
            }
        }
        while (next < names.length && names[next].equals(ANY_DIRECTORIES)) {
            next++;
        }
        return next == names.length;
    }

    // The same, for the characters of a name
    private static boolean isName(String pattern, String name) {
        if (pattern.indexOf('*') < 0) {
            return pattern.equals(name);
        }
        if (name.equals(PARENT)) {
            return false;
        }
        int retryPattern = -1;
        int retryName = -1;
        int next = 0;
        int position = 0;
        while (position < name.length()) {
            if (next < pattern.length() && pattern.charAt(next) == '*') {
                next++;
                retryPattern = next;
                retryName = position;
            } else if (next < pattern.length() && pattern.charAt(next) == name.charAt(position)) {
                next++;
                position++;
            } else if (retryPattern >= 0) {
                next = retryPattern;
                retryName++;
                position = retryName;
            } else {
                return false;
            }
        }
        while (next < pattern.length() && pattern.charAt(next) == '*') {
            next++;
        }
        return next == pattern.length();
    }
}
