package stau.metro.ci;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/// What the file of a service of continuous integration has at its top, and in one of the entries there: the names of
/// its jobs and settings. It reads the lines and not the YAML, without a library: a line that it does not understand
/// counts as one more name, so that nothing is taken for less than it is.
final class YamlOutline {

    private YamlOutline() {
    }

    /// The names that start a line.
    static @NotNull List<@NonNls String> topOf(@NotNull @NonNls String text) {
        return namesIn(linesOf(text), 0);
    }

    /// The names of the entries of one that is at the top, whatever their indentation.
    static @NotNull List<@NonNls String> under(@NotNull @NonNls String text, @NotNull @NonNls String name) {
        final List<String> inside = new ArrayList<>();
        boolean found = false;
        for (final String line : linesOf(text)) {
            if (indentOf(line) == 0) {
                found = nameOf(line).equals(name);
            } else if (found) {
                inside.add(line);
            }
        }
        return inside.isEmpty() ? List.of() : namesIn(inside, indentOf(inside.getFirst()));
    }

    // Those with something else than space or a comment
    private static List<String> linesOf(String text) {
        return text.lines().filter(line -> !line.isBlank() && !line.stripLeading().startsWith("#")).toList();
    }

    private static List<String> namesIn(List<String> lines, int indent) {
        return lines.stream().filter(line -> indentOf(line) <= indent).map(YamlOutline::nameOf).toList();
    }

    private static int indentOf(String line) {
        return line.length() - line.stripLeading().length();
    }

    private static String nameOf(String line) {
        return line.strip().replaceFirst("\\s*:(?:\\s.*)?$", "");
    }
}
