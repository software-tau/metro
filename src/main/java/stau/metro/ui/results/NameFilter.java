package stau.metro.ui.results;

import com.intellij.psi.codeStyle.MinusculeMatcher;
import com.intellij.psi.codeStyle.NameUtil;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.function.Predicate;

/// What the text a user types in the filter field of a results table keeps: the names that contain it, in any case,
/// and those that the platform matches with it as the initials of camel humps, as the search of the IDE does ("cc"
/// matches `CyclomaticComplexity`).
final class NameFilter {

    private NameFilter() {
    }

    /// @param text what the user typed, not empty and without spaces at the ends
    static @NotNull Predicate<String> of(@NotNull String text) {
        final String lowerText = text.toLowerCase(Locale.ROOT);
        // The star lets the pattern match from inside a name, not only from its start
        final MinusculeMatcher humps = NameUtil.buildMatcher("*" + text).build();
        return name -> name.toLowerCase(Locale.ROOT).contains(lowerText) || humps.matches(name);
    }
}
