package stau.metro.profile;

import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/// The rules a profile name must follow to be the name of a file on any operating system.
public final class ProfileNames {

    // Characters no file system accepts in a name, and the control characters
    private static final Pattern FORBIDDEN = Pattern.compile("[/\\\\:*?\"<>|\\p{Cntrl}]");
    // Device names reserved by Windows, with or without an extension
    private static final Pattern RESERVED = Pattern.compile("(?i)(CON|PRN|AUX|NUL|COM[0-9]|LPT[0-9])");

    private ProfileNames() {
    }

    /// Whether the name can be used as the name of a profile file: not blank, no path separator or other character
    /// forbidden in file names, not ending in a dot or a space, and not a name reserved by Windows.
    public static boolean isValid(@NotNull String name) {
        if (name.isBlank() || name.endsWith(".") || name.endsWith(" ") || FORBIDDEN.matcher(name).find()) {
            return false;
        }
        final int dot = name.indexOf('.');
        final String base = dot < 0 ? name : name.substring(0, dot);
        return !RESERVED.matcher(base.toUpperCase(Locale.ROOT)).matches();
    }

    /// `baseName` if it is free, else the first of `baseName (2)`, `baseName (3)`... that is.
    static String nextFree(@NotNull String baseName, @NotNull Predicate<String> exists) {
        if (!exists.test(baseName)) {
            return baseName;
        }
        for (int number = 2; ; number++) {
            final String candidate = baseName + " (" + number + ")";
            if (!exists.test(candidate)) {
                return candidate;
            }
        }
    }
}
