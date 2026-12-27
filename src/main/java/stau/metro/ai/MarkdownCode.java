package stau.metro.ai;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

/// Code inside Markdown, whatever backticks it has of its own: what surrounds it has more of them in a row (CommonMark,
/// fenced code blocks and code spans).
final class MarkdownCode {

    private static final int FENCE = 3;

    private MarkdownCode() {
    }

    /// @param code ended by a line feed, or empty
    static @NonNls @NotNull String block(@NonNls @NotNull String language, @NonNls @NotNull String code) {
        final String fence = "`".repeat(Math.max(FENCE, longestRun(code) + 1));
        return fence + language + '\n' + code + fence;
    }

    static @NonNls @NotNull String span(@NonNls @NotNull String text) {
        final int run = longestRun(text);
        final String ticks = "`".repeat(run + 1);
        // the spaces, which are not shown, keep the backticks at the ends apart
        return run == 0 ? ticks + text + ticks : ticks + ' ' + text + ' ' + ticks;
    }

    private static int longestRun(String text) {
        int longest = 0;
        int run = 0;
        for (int i = 0; i < text.length(); i++) {
            run = text.charAt(i) == '`' ? run + 1 : 0;
            longest = Math.max(longest, run);
        }
        return longest;
    }
}
