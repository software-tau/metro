package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;
import stau.metro.run.RowKeys;

import java.util.function.ToIntFunction;

/** Cuts a name at the start, where the names of a table are alike, so that its end, which tells them apart, shows. */
public final class LeftEllipsis {

    private static final String ELLIPSIS = "…";

    private LeftEllipsis() {
    }

    /**
     * @return the text when it fits in the width; otherwise "…" and the longest end of it that fits, which starts
     * right after a '.' of the part before the first '(' and before the qualifier of a key ({@link RowKeys}) when
     * such an end fits, and at any character when not; "…" alone when nothing fits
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
        for (int start = 1; start < text.length(); start++) {
            final String cut = ELLIPSIS + text.substring(start);
            if (widthOf.applyAsInt(cut) <= width) {
                return cut;
            }
        }
        return ELLIPSIS;
    }

    /** @return the shortest cut of the text that keeps its own name whole: "…" and what follows the last such '.' */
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
}
