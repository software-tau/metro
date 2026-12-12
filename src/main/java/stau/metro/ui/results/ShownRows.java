package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;

/**
 * The header and some rows of a table as text, as Copy and Copy as Markdown put them in the clipboard: the visible
 * columns in their visible order, which leaves the hidden ones out, and the rows in the order given.
 */
final class ShownRows {

    private final String[] header;
    private final List<String[]> rows;

    private ShownRows(@NotNull String[] header, @NotNull List<String[]> rows) {
        this.header = header;
        this.rows = rows;
    }

    /**
     * Called in the EDT.
     * @param rows       the rows, as {@code columnText} reads them: view rows of the table, unless it reads another
     *                   model
     * @param columnText for a view column, the text of its cell in a row; called once per column
     */
    static @NotNull ShownRows of(@NotNull NavigatableTable table, int @NotNull [] rows,
                                 @NotNull IntFunction<IntFunction<@NotNull String>> columnText) {
        final int columns = table.getColumnCount();
        final String[] header = new String[columns];
        final List<IntFunction<String>> texts = new ArrayList<>(columns);
        for (int column = 0; column < columns; column++) {
            header[column] = table.getColumnName(column);
            texts.add(columnText.apply(column));
        }
        final List<String[]> cellRows = new ArrayList<>(rows.length);
        for (int row : rows) {
            final String[] cells = new String[columns];
            for (int column = 0; column < columns; column++) {
                cells[column] = texts.get(column).apply(row);
            }
            cellRows.add(cells);
        }
        return new ShownRows(header, cellRows);
    }

    @NotNull String[] header() {
        return header;
    }

    @NotNull List<String[]> rows() {
        return rows;
    }
}
