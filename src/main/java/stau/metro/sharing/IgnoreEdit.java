package stau.metro.sharing;

import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// The change to the text of a `.gitignore` that makes Git see some files of the `.idea` directory next to it, and go
/// on ignoring the rest of that directory.
///
/// Git never looks inside a directory that it ignores, so a rule for the directory (`.idea/`) has to become one for
/// what it holds (`.idea/*`) before an exception (`!.idea/stau-metro-baseline.xml`) has any effect. A rule without a
/// slash at the start or in the middle also ignores the `.idea` directories further down, and with the asterisk it
/// would not any more: it becomes `**/.idea/*`, which still does.
final class IgnoreEdit {

    private static final @NonNls String EXCEPTION = "!" + Project.DIRECTORY_STORE_FOLDER + "/";
    // The group is what goes before the name of the directory, and the second one, that the rule is for its contents
    private static final Pattern IDEA_RULE = Pattern.compile("(/|\\*\\*/)?\\.idea(?:/|(/\\*{1,2}))?");

    private IgnoreEdit() {
    }

    /// Whether the pattern ignores the whole `.idea` directory or all it holds, and nothing else.
    static boolean understands(@NotNull @NonNls String pattern) {
        return IDEA_RULE.matcher(pattern).matches();
    }

    /// The text with the exceptions for the files after the last rule that ignores `.idea`, and with every such rule
    /// changed to one that lets the exceptions work. The other lines stay as they are.
    ///
    /// @param text      the text of a `.gitignore`, with a line feed between its lines
    /// @param fileNames the files of `.idea` that Git has to see
    /// @return the new text, the same if nothing had to change, or `null` if no line ignores `.idea`
    static @Nullable String edited(@NotNull String text, @NotNull Collection<@NonNls String> fileNames) {
        final List<String> lines = new ArrayList<>(Arrays.asList(text.split("\n", -1)));
        int last = -1;
        for (int i = 0; i < lines.size(); i++) {
            final Matcher rule = IDEA_RULE.matcher(withoutTrailingSpaces(lines.get(i)));
            if (rule.matches()) {
                last = i;
                if (rule.group(2) == null) {
                    lines.set(i, ("/".equals(rule.group(1)) ? "/" : "**/") + Project.DIRECTORY_STORE_FOLDER + "/*");
                }
            }
        }
        if (last < 0) {
            return null;
        }
        // The new exceptions go after the ones there are, which only count after the rule
        int end = last + 1;
        while (end < lines.size() && lines.get(end).startsWith(EXCEPTION)) {
            end++;
        }
        final List<String> there = lines.subList(last + 1, end).stream()
                .map(IgnoreEdit::withoutTrailingSpaces).toList();
        lines.addAll(end, fileNames.stream().map(EXCEPTION::concat).filter(line -> !there.contains(line)).toList());
        return String.join("\n", lines);
    }

    /// The line, from 0, with the exception for a file of `.idea`; 0 if there is none.
    static int lineOf(@NotNull String text, @NotNull @NonNls String fileName) {
        return Math.max(0, Arrays.asList(text.split("\n", -1)).lastIndexOf(EXCEPTION + fileName));
    }

    // Git leaves them out
    private static String withoutTrailingSpaces(String line) {
        return line.replaceFirst(" +$", "");
    }
}
