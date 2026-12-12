package stau.metro.ui.results;

import com.intellij.openapi.ide.CopyPasteManager;
import org.jetbrains.annotations.NotNull;
import stau.metro.export.MarkdownTable;

import java.awt.datatransfer.StringSelection;
import java.util.function.IntFunction;

/**
 * Rows of a table as a Markdown table for the clipboard, to paste in a pull request, an issue or another Markdown
 * document (see {@link MarkdownTable}): the visible columns in their visible order, the values as the table shows
 * them, a value beyond a threshold marked with text, and the numbers aligned to the right. The Summary puts its global
 * line above.
 */
final class TableMarkdown {
    private TableMarkdown() {
    }

    /** Called in the EDT. @return the selected rows of the table, in its order */
    static @NotNull String selection(@NotNull NavigatableTable table) {
        return of(table, table.getSelectedRows());
    }

    static @NotNull String of(@NotNull NavigatableTable table, int @NotNull [] viewRows) {
        return of(table, viewRows, table::markdownColumn);
    }

    /**
     * @param rows       the rows, as {@code columnText} reads them
     * @param columnText for a view column of the table, the text of its cell in a row; called once per column
     */
    static @NotNull String of(@NotNull NavigatableTable table, int @NotNull [] rows,
                              @NotNull IntFunction<IntFunction<@NotNull String>> columnText) {
        final ShownRows shown = ShownRows.of(table, rows, columnText);
        final boolean[] right = new boolean[shown.header().length];
        for (int column = 0; column < right.length; column++) {
            right[column] = table.isNumberColumn(column);
        }
        return MarkdownTable.document(table.markdownHeading(), shown.header(), right, shown.rows());
    }

    /** Puts the text in the clipboard */
    static void copy(@NotNull String markdown) {
        CopyPasteManager.getInstance().setContents(new StringSelection(markdown));
    }
}
