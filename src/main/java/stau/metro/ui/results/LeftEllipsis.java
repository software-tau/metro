package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;
import stau.metro.run.RowKeys;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * Cuts a name at the start, where the names of a table are alike, so that its end, which tells them apart, shows. The
 * name of a method stays before its parameters: a long list of them is what is cut then.
 */
public final class LeftEllipsis {

    private static final String ELLIPSIS = "…";

    private LeftEllipsis() {
    }

    /**
     * @return the text when it fits in the width; otherwise the first of these that fits:
     * <ol>
     * <li>"…" and the longest end of the text that starts right after a '.' of the part before the first '(' and
     * before the qualifier of a key ({@link RowKeys});</li>
     * <li>for a method, its own name with the first of its parameters that fit and "…" in place of the others:
     * "…find(String, …)";</li>
     * <li>"…" and the longest end of the text, for a method of its own name with "(…)", that starts at any
     * character.</li>
     * </ol>
     * "…" alone when nothing fits
     */
    public static @NotNull String fit(@NotNull String text, int width, @NotNull ToIntFunction<String> widthOf) {
        if (widthOf.applyAsInt(text) <= width) {
            return text;
        }
        final int end = endOfName(text);
        for (int dot = text.indexOf('.'); dot >= 0 && dot < end; dot = text.indexOf('.', dot + 1)) {
            final String cut = ELLIPSIS + text.substring(dot + 1);
            if (widthOf.applyAsInt(cut) <= width) {
                return cut;
            }
        }
        String shortest = text;
        for (String cut : withFewerParameters(shortest(text))) {
            if (widthOf.applyAsInt(cut) <= width) {
                return cut;
            }
            shortest = cut;
        }
        for (int start = 1; start < shortest.length(); start++) {
            final String cut = ELLIPSIS + shortest.substring(start);
            if (widthOf.applyAsInt(cut) <= width) {
                return cut;
            }
        }
        return ELLIPSIS;
    }

    /**
     * @return the shortest cut at the start of the text that keeps its own name whole, with every parameter of a
     * method: "…" and what follows the last such '.'
     */
    static @NotNull String shortest(@NotNull String text) {
        final int dot = text.lastIndexOf('.', endOfName(text) - 1);
        return dot < 0 ? text : ELLIPSIS + text.substring(dot + 1);
    }

    // Where the dots that separate the packages and the classes end
    private static int endOfName(String text) {
        final int qualifier = RowKeys.qualifierStart(text);
        final int parenthesis = text.indexOf('(');
        return parenthesis < 0 || parenthesis > qualifier ? qualifier : parenthesis;
    }

    // The name of a method with all its parameters but the last one, but the last two... and with none, each with "…" in
    // place of those that are not there; empty for a name without parameters
    private static List<String> withFewerParameters(String name) {
        final int close = RowKeys.qualifierStart(name) - 1;
        if (close < 0 || name.charAt(close) != ')') {
            return List.of();
        }
        // Where each parameter starts, the last one first: after a ',' that is not inside the type of a parameter, as
        // that of Map<String, Integer> is, or after the parenthesis that the last one closes. A Kotlin name between
        // backticks can have parentheses of its own before it
        final List<Integer> starts = new ArrayList<>();
        int depth = 0;
        int at = close - 1;
        for (; at >= 0; at--) {
            final char c = name.charAt(at);
            if (c == ')' || c == ']' || c == '>' && !(at > 0 && name.charAt(at - 1) == '-')) {
                depth++;
            } else if (c == '(' && depth == 0) {
                break;
            } else if (c == '(' || c == '[' || c == '<') {
                depth--;
            } else if (c == ',' && depth == 0) {
                starts.add(at + 1);
            }
        }
        if (at < 0 || at == close - 1) {
            return List.of();
        }
        starts.add(at + 1);
        final String end = ELLIPSIS + name.substring(close);
        return starts.stream()
                .map(start -> name.substring(0, start) + (name.charAt(start - 1) == ',' ? " " : "") + end).toList();
    }
}
