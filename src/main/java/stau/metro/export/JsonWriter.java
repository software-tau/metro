package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.PrintWriter;
import java.util.ArrayDeque;
import java.util.Deque;

/// A small streaming writer of JSON (RFC 8259), so that the plugin needs no library for it. Objects and arrays that
/// are not [compact][#beginObject(boolean)] have one member per line, indented by two spaces; a compact one, and
/// everything inside it, is on one line. Lines end in `\n`, whatever the system.
///
/// The writer does not check that the calls make a document: the caller opens and closes what it writes, a member has
/// its name written first and an array has none.
public final class JsonWriter {

    private static final String INDENT = "  ";

    // An open object or array: whether it has a member yet, and whether it is written on one line
    private static final class Level {
        private final boolean compact;
        private boolean hasMembers = false;

        private Level(boolean compact) {
            this.compact = compact;
        }
    }

    private final PrintWriter out;
    private final Deque<Level> levels = new ArrayDeque<>();
    // A name was written: the value that follows goes on the same line, after the colon
    private boolean afterName = false;

    public JsonWriter(@NotNull PrintWriter out) {
        this.out = out;
    }

    /// Writes `{`; the members, one per line, until [#endObject].
    public JsonWriter beginObject() {
        return beginObject(false);
    }

    /// @param compact whether the object, and what it holds, goes on one line
    public JsonWriter beginObject(boolean compact) {
        return begin('{', compact);
    }

    public JsonWriter endObject() {
        return end('}');
    }

    public JsonWriter beginArray() {
        return beginArray(false);
    }

    public JsonWriter beginArray(boolean compact) {
        return begin('[', compact);
    }

    public JsonWriter endArray() {
        return end(']');
    }

    private JsonWriter begin(char open, boolean compact) {
        beforeValue();
        out.print(open);
        levels.push(new Level(compact || !levels.isEmpty() && levels.peek().compact));
        return this;
    }

    private JsonWriter end(char close) {
        final Level level = levels.pop();
        if (level.hasMembers && !level.compact) {
            out.print('\n');
            indent(levels.size());
        }
        out.print(close);
        if (levels.isEmpty()) {
            out.print('\n');
        }
        return this;
    }

    /// Writes the name of the next member of an object.
    public JsonWriter name(@NonNls @NotNull String name) {
        separate();
        string(name);
        out.print(": ");
        afterName = true;
        return this;
    }

    public JsonWriter value(@Nullable String value) {
        if (value == null) {
            return nullValue();
        }
        beforeValue();
        string(value);
        return this;
    }

    public JsonWriter value(boolean value) {
        beforeValue();
        out.print(value);
        return this;
    }

    public JsonWriter value(long value) {
        beforeValue();
        out.print(value);
        return this;
    }

    /// Writes a number already formatted as JSON: the caller gives a plain decimal, which is one.
    public JsonWriter number(@NonNls @NotNull String number) {
        beforeValue();
        out.print(number);
        return this;
    }

    /// Writes a number as the shortest plain decimal; `null` if it is not finite, which JSON does not have.
    public JsonWriter value(double value) {
        return Double.isFinite(value) ? number(text(value)) : nullValue();
    }

    /// A number as [#value(double)] writes it.
    public static @NonNls @NotNull String text(double value) {
        return ExportNumbers.decimal(value);
    }

    public JsonWriter nullValue() {
        beforeValue();
        out.print("null");
        return this;
    }

    // The comma and the line of a member that is not the first, unless it is the value of a name
    private void beforeValue() {
        if (afterName) {
            afterName = false;
        } else if (!levels.isEmpty()) {
            separate();
        }
    }

    private void separate() {
        final Level level = levels.peek();
        if (level.hasMembers) {
            out.print(level.compact ? ", " : ",");
        }
        level.hasMembers = true;
        if (!level.compact) {
            out.print('\n');
            indent(levels.size());
        }
    }

    private void indent(int depth) {
        for (int i = 0; i < depth; i++) {
            out.print(INDENT);
        }
    }

    /// Writes the text as a JSON string: the quote, the backslash and the control characters are escaped, and so are
    /// U+2028 and U+2029, which a script in JavaScript would take for line ends. A surrogate that has no pair becomes
    /// the replacement character, so that the file is valid UTF-8.
    private void string(String text) {
        out.print('"');
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            switch (c) {
                case '"' -> out.print("\\\"");
                case '\\' -> out.print("\\\\");
                case '\n' -> out.print("\\n");
                case '\r' -> out.print("\\r");
                case '\t' -> out.print("\\t");
                case '\b' -> out.print("\\b");
                case '\f' -> out.print("\\f");
                default -> {
                    if (c < ' ' || c == '\u007F' || c == ' ' || c == ' ') {
                        out.print(String.format("\\u%04x", (int) c));
                    } else if (Character.isHighSurrogate(c) && i + 1 < text.length()
                            && Character.isLowSurrogate(text.charAt(i + 1))) {
                        out.print(c);
                        out.print(text.charAt(++i));
                    } else if (Character.isSurrogate(c)) {
                        out.print('�');
                    } else {
                        out.print(c);
                    }
                }
            }
        }
        out.print('"');
    }
}
