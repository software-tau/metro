package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.thresholds.Severity;

import java.util.List;
import java.util.regex.Pattern;

/// A table in GitHub Flavored Markdown, to paste in a pull request, an issue or another Markdown document: the header
/// row, the delimiter row with the alignment of each column, then one line per row, optionally under a paragraph.
/// Every cell is plain text, escaped so that a name such as `Map<K, V>`, `a|b` or `Outer$Inner` shows as it is
/// instead of being read as Markdown, HTML or math. It knows nothing of the IDE, so that the results view and the CI
/// command can share it.
public final class MarkdownTable {

    /// The marker of a value beyond a warning threshold; text, so that the table does not rely on colour.
    public static final @NonNls String WARNING_MARK = "\u26A0\uFE0F";
    /// The marker of a value beyond an error threshold.
    public static final @NonNls String ERROR_MARK = "\u26D4";

    // The ASCII punctuation that GitHub reads as Markdown in a cell: code spans, emphasis, strikethrough, links and
    // images, HTML tags, entities, math, the cell separator, and the backslash itself
    private static final Pattern SPECIAL = Pattern.compile("[\\\\`*_~\\[\\]<>&$|]");
    // A line break ends the row of a table, and a tab shifts the columns of a text copy
    private static final Pattern LINE_BREAKS = Pattern.compile("[\\t\\r\\n]+");
    // What starts a block when it opens a paragraph, once the punctuation of a cell is escaped: a heading, a list item,
    // a thematic break or a setext underline
    private static final Pattern BLOCK_MARKER = Pattern.compile("^[#+=-]");
    // The number of an ordered list item, followed by a space or nothing: the dot or the parenthesis after it is
    // escaped, so that "1.5 times" stays as it is
    private static final Pattern LIST_NUMBER = Pattern.compile("^(\\d{1,9})([.)])(?=\\s|$)");

    private MarkdownTable() {
    }

    /// @return the text on one line: each run of tabs and line breaks turned into a space
    public static @NotNull String oneLine(@NotNull String text) {
        return LINE_BREAKS.matcher(text).replaceAll(" ");
    }

    /// @return the text as the content of a cell of a table: on one line, with the Markdown punctuation escaped with a
    /// backslash. At the start of a paragraph it may still open a block: see [#paragraph].
    public static @NotNull String escape(@NotNull String text) {
        return SPECIAL.matcher(oneLine(text)).replaceAll("\\\\$0");
    }

    /// @return the text as a paragraph of one line: escaped as a cell, without the leading spaces (four would make a
    /// code block), and with what would open a heading, a list item, a thematic break or a setext underline escaped
    public static @NotNull String paragraph(@NotNull String text) {
        final String escaped = escape(text).stripLeading();
        if (BLOCK_MARKER.matcher(escaped).find()) {
            return '\\' + escaped;
        }
        return LIST_NUMBER.matcher(escaped).replaceFirst("$1\\\\$2");
    }

    /// @param heading the paragraph above the table, in plain text; null or blank for none
    /// @return the paragraph, a blank line and the table of [#of], or the table alone
    public static @NotNull String document(@Nullable String heading, @NotNull String @NotNull [] header,
                                           boolean @NotNull [] alignedRight,
                                           @NotNull List<@NotNull String @NotNull []> rows) {
        final String table = of(header, alignedRight, rows);
        return heading == null || heading.isBlank() ? table : paragraph(heading) + "\n\n" + table;
    }

    /// @return the marker of a severity beyond a threshold; empty for none
    public static @NonNls @NotNull String mark(@NotNull Severity severity) {
        return switch (severity) {
            case WARNING -> WARNING_MARK;
            case ERROR -> ERROR_MARK;
            case NONE, OK -> "";
        };
    }

    /// @return the value followed by the marker of its severity (`23 ⚠️`, `40 ⛔`), or the value alone when it is
    /// within its thresholds or has none
    public static @NotNull String marked(@NotNull String value, @NotNull Severity severity) {
        return severity.isProblem() ? value + ' ' + mark(severity) : value;
    }

    /// @param header       the name of each column
    /// @param alignedRight for each column, whether it holds numbers, which are aligned to the right
    /// @param rows         the cells of each row, as many as the columns, in plain text
    /// @return the table, each line ended by a line feed; the header alone without rows, and nothing without columns
    public static @NotNull String of(@NotNull String @NotNull [] header, boolean @NotNull [] alignedRight,
                                     @NotNull List<@NotNull String @NotNull []> rows) {
        return of(header, alignedRight, new boolean[header.length], rows);
    }

    /// As [#of(String[], boolean[], List)], with columns whose cells are already Markdown, such as a link: they are
    /// written as they are, on one line, and the responsibility of escaping what is in them is the caller's.
    ///
    /// @param markdown for each column, whether its cells are Markdown instead of plain text
    public static @NotNull String of(@NotNull String @NotNull [] header, boolean @NotNull [] alignedRight,
                                     boolean @NotNull [] markdown,
                                     @NotNull List<@NotNull String @NotNull []> rows) {
        if (header.length != alignedRight.length || header.length != markdown.length) {
            throw new IllegalArgumentException("one alignment per column");
        }
        if (header.length == 0) {
            return "";
        }
        final StringBuilder table = new StringBuilder();
        appendRow(table, header, new boolean[header.length]);
        table.append('|');
        for (boolean right : alignedRight) {
            table.append(right ? " ---: |" : " --- |");
        }
        table.append('\n');
        for (String[] row : rows) {
            if (row.length != header.length) {
                throw new IllegalArgumentException("one cell per column");
            }
            appendRow(table, row, markdown);
        }
        return table.toString();
    }

    private static void appendRow(@NotNull StringBuilder table, @NotNull String @NotNull [] cells,
                                  boolean @NotNull [] markdown) {
        table.append('|');
        for (int i = 0; i < cells.length; i++) {
            table.append(' ').append(markdown[i] ? oneLine(cells[i]) : escape(cells[i])).append(" |");
        }
        table.append('\n');
    }
}
