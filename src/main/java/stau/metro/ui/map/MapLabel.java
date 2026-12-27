package stau.metro.ui.map;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/// What a rectangle of the map says of its element, and what the title of a group says, in the room they have. The tab
/// and the SVG of the export write the same.
///
/// The classes of a package begin alike, and the start of a name cut after "Abst" is of several: a name goes on in the
/// next line at its capital letters before it is cut, and one that would say too little is not written. The value is what
/// the color is about, so it has its line before the name has a second one.
final class MapLabel {

    // The characters under which the start of a name could be of any of its neighbours
    private static final int MIN_CHARACTERS = 6;
    // The most lines of a name: the parameters of a method would fill the rectangle
    private static final int MAX_NAME_LINES = 3;
    private static final String ELLIPSIS = "…";

    private final ToIntFunction<String> widthOf;
    private final int firstWidth;
    private final int width;

    /// @param firstWidth the room of the first line, which the mark of the rectangle may share
    /// @param width      that of the others
    MapLabel(int firstWidth, int width, @NotNull ToIntFunction<String> widthOf) {
        this.firstWidth = firstWidth;
        this.width = width;
        this.widthOf = widthOf;
    }

    /// @param rows the lines there is height for
    /// @return the lines of the rectangle: its name, whole or up to an ellipsis, and its value, or the one of the two
    ///         that fits; empty when neither does
    @NotNull List<String> lines(@NotNull String name, @Nullable String value, int rows) {
        if (rows < 1) {
            return List.of();
        }
        final String below = value == null || rows == 1 ? null : fitting(value, width);
        if (below != null) {
            final List<String> lines = name(name, rows - 1);
            if (!lines.isEmpty()) {
                lines.add(below);
                return lines;
            }
        }
        final List<String> lines = name(name, rows);
        // without the name, a number whose metric is not said would say nothing: "4"
        final boolean alone = lines.isEmpty() && value != null && widthOf.applyAsInt(value) <= firstWidth;
        return alone ? List.of(value) : lines;
    }

    // "WMC 184", or "184" where the abbreviation of the metric does not fit
    private @Nullable String fitting(String value, int room) {
        if (widthOf.applyAsInt(value) <= room) {
            return value;
        }
        final String number = value.substring(value.lastIndexOf(' ') + 1);
        return widthOf.applyAsInt(number) <= room ? number : null;
    }

    // The first form of the name that fits whole or, when none does, the start of the shortest one
    private List<String> name(String name, int rows) {
        final int most = Math.min(rows, MAX_NAME_LINES);
        List<String> lines = List.of();
        for (String form : forms(name)) {
            lines = new ArrayList<>(most + 1);
            if (wrap(form, most, lines)) {
                return lines;
            }
        }
        return String.join("", lines).replace(ELLIPSIS, "").length() < MIN_CHARACTERS ? List.of() : lines;
    }

    // "Trie.put(K, V)", "…put(K, V)" and "…put(…)": the name of its class is the same for all the methods of a file
    private static List<String> forms(String name) {
        final int parenthesis = name.indexOf('(');
        final int dot = name.lastIndexOf('.', parenthesis < 0 ? name.length() : parenthesis);
        final List<String> forms = new ArrayList<>(List.of(name));
        final String own = dot < 0 ? name : ELLIPSIS + name.substring(dot + 1);
        if (dot >= 0) {
            forms.add(own);
        }
        if (parenthesis >= 0 && !name.endsWith("()")) {
            forms.add(own.substring(0, own.indexOf('(')) + "(" + ELLIPSIS + ")");
        }
        return forms;
    }

    /// Adds the lines of a text broken where a word of it starts, the last one with an ellipsis when there is more
    ///
    /// @return whether the text is whole
    private boolean wrap(String text, int rows, List<String> lines) {
        int start = 0;
        while (start < text.length()) {
            final int room = lines.isEmpty() ? firstWidth : width;
            final int end = endOfLine(text, start, room);
            if (end == start || end < text.length() && lines.size() == rows - 1) {
                lines.add(cutEnd(text.substring(start), room, widthOf));
                return false;
            }
            lines.add(text.substring(start, end).strip());
            start = end;
        }
        return true;
    }

    // The end of the last word that fits from the start, which is the start when the first one does not
    private int endOfLine(String text, int start, int room) {
        int end = start;
        for (int next = start + 1; next <= text.length(); next++) {
            if (next == text.length() || startsWord(text, next)) {
                if (widthOf.applyAsInt(text.substring(start, next).strip()) > room) {
                    return end;
                }
                end = next;
            }
        }
        return end;
    }

    // "Abstract|Patricia|Trie", "LRU|Map", "Trie.|put|(K, |V)"
    private static boolean startsWord(String text, int at) {
        final char before = text.charAt(at - 1);
        final char here = text.charAt(at);
        if (before == '.' || before == '_' || before == ' ') {
            return true;
        }
        final char after = at + 1 < text.length() ? text.charAt(at + 1) : ' ';
        if (here == '(') {
            return after != ')' && after != ELLIPSIS.charAt(0);
        }
        return Character.isUpperCase(here) && (Character.isLetterOrDigit(before) || before == '$')
                && (!Character.isUpperCase(before) || Character.isLowerCase(after));
    }

    /// The title of a package: its name or, when it does not fit, what tells it from the others, its last parts after
    /// an ellipsis, down to the start of the last one
    static @NotNull String packageTitle(@NotNull String name, int width, @NotNull ToIntFunction<String> widthOf) {
        if (widthOf.applyAsInt(name) <= width) {
            return name;
        }
        for (int dot = name.indexOf('.'); dot >= 0; dot = name.indexOf('.', dot + 1)) {
            final String cut = ELLIPSIS + name.substring(dot + 1);
            if (widthOf.applyAsInt(cut) <= width) {
                return cut;
            }
        }
        return cutEnd(name.substring(name.lastIndexOf('.') + 1), width, widthOf);
    }

    /// The title of a file: its name, without the extension when there is no room for both, or the start of it
    static @NotNull String fileTitle(@NotNull String name, int width, @NotNull ToIntFunction<String> widthOf) {
        final int dot = name.lastIndexOf('.');
        // after the extension there may be what tells it from another file of the same name: "Utils.kt (main/kotlin)"
        final boolean cutExtension = dot > 0 && name.indexOf(' ', dot) < 0 && widthOf.applyAsInt(name) > width;
        return cutEnd(cutExtension ? name.substring(0, dot) : name, width, widthOf);
    }

    /// @return the text, or the start of it that fits in the width with an ellipsis; empty when nothing fits
    static @NotNull String cutEnd(@NotNull String text, int width, @NotNull ToIntFunction<String> widthOf) {
        if (widthOf.applyAsInt(text) <= width) {
            return text;
        }
        for (int end = text.length() - 1; end > 0; end--) {
            final String cut = text.substring(0, end) + ELLIPSIS;
            if (widthOf.applyAsInt(cut) <= width) {
                return cut;
            }
        }
        return "";
    }
}
