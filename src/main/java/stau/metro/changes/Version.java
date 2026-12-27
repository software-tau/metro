package stau.metro.changes;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.editor.LiveValue;
import stau.metro.editor.MeasuredElement;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/// An element in one of the two versions of a changed file. Two of them are the same only if they are the same object.
final class Version {

    // how many words in a row make a piece of the text
    private static final int PIECE = 3;

    private final int file;
    private final MeasuredElement element;
    private final String text;
    private final boolean suppressed;
    private @Nullable Set<Integer> pieces = null;

    /// @param file       which of the changed files it is in: the same number for its two versions
    /// @param text       the whole text of the element
    /// @param suppressed whether the code asks not to report its values
    Version(int file, @NotNull MeasuredElement element, @NotNull String text, boolean suppressed) {
        this.file = file;
        this.element = element;
        this.text = text;
        this.suppressed = suppressed;
    }

    int file() {
        return file;
    }

    @NotNull MeasuredElement element() {
        return element;
    }

    boolean suppressed() {
        return suppressed;
    }

    boolean isMethod() {
        return element.level() == MetricLevel.METHOD;
    }

    /// Whether the code is the same, whatever the space in it.
    boolean hasCodeOf(@NotNull Version other) {
        return StringUtil.equalsIgnoreWhitespaces(text, other.text);
    }

    /// The value of the metric of another value, or `null` if the element has none.
    @Nullable LiveValue valueOf(@NotNull LiveValue other) {
        for (final LiveValue value : element.values()) {
            if (value.metric().equals(other.metric())) {
                return value;
            }
        }
        return null;
    }

    /// The pieces of the text: each three words or signs in a row, whatever the space between them. An element that is
    /// only renamed, moved or indented in another way keeps nearly all of them.
    @NotNull Set<Integer> pieces() {
        Set<Integer> known = pieces;
        if (known == null) {
            ProgressManager.checkCanceled();
            known = piecesOf(text);
            pieces = known;
        }
        return known;
    }

    private static Set<Integer> piecesOf(String text) {
        final Set<Integer> found = new HashSet<>();
        final int[] last = new int[PIECE];
        int words = 0;
        int start = 0;
        while (start < text.length()) {
            final int end = endOfWord(text, start);
            if (end > start) {
                System.arraycopy(last, 1, last, 0, PIECE - 1);
                last[PIECE - 1] = text.substring(start, end).hashCode();
                if (++words >= PIECE) {
                    found.add(Arrays.hashCode(last));
                }
            }
            start = Math.max(end, start + 1);
        }
        return found;
    }

    // Where the word that starts there ends: a name, a number or a single sign; the start itself for a space
    private static int endOfWord(String text, int start) {
        int end = start;
        while (end < text.length() && Character.isJavaIdentifierPart(text.charAt(end))) {
            end++;
        }
        return end > start || Character.isWhitespace(text.charAt(start)) ? end : start + 1;
    }
}
