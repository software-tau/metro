package stau.metro.ui.results;

import com.intellij.ide.CopyProvider;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.ide.CopyPasteManager;
import org.jetbrains.annotations.NotNull;

import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.util.Arrays;
import java.util.List;

/**
 * The selected rows of a table as text for the clipboard: the header row, then one line per row, with the visible
 * columns in their visible order and the values as the table shows them. The text is separated by tabs, to paste in a
 * spreadsheet; an HTML table travels with it, so that a document keeps the table.
 */
final class TableCopy implements Transferable {

    private static final DataFlavor[] FLAVORS = {DataFlavor.allHtmlFlavor, DataFlavor.stringFlavor};

    private final String text;
    private final String html;

    private TableCopy(@NotNull String text, @NotNull String html) {
        this.text = text;
        this.html = html;
    }

    /** @return the header row and the selected rows of the table, with the text its {@code cellText} gives */
    static @NotNull TableCopy of(@NotNull NavigatableTable table) {
        final int columns = table.getColumnCount();
        final String[] header = new String[columns];
        for (int column = 0; column < columns; column++) {
            header[column] = table.getColumnName(column);
        }
        final List<String[]> rows = Arrays.stream(table.getSelectedRows()).mapToObj(row -> {
            final String[] cells = new String[columns];
            for (int column = 0; column < columns; column++) {
                cells[column] = table.cellText(row, column);
            }
            return cells;
        }).toList();
        return new TableCopy(text(header, rows), html(header, rows));
    }

    static @NotNull String text(@NotNull String[] header, @NotNull List<String[]> rows) {
        final StringBuilder text = new StringBuilder();
        appendLine(text, header);
        rows.forEach(row -> appendLine(text, row));
        return text.toString();
    }

    private static void appendLine(StringBuilder text, String[] cells) {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                text.append('\t');
            }
            // a tab or a line break inside a cell would shift the columns or the rows
            text.append(cells[i].replaceAll("[\\t\\r\\n]+", " "));
        }
        text.append('\n');
    }

    static @NotNull String html(@NotNull String[] header, @NotNull List<String[]> rows) {
        final StringBuilder html = new StringBuilder("<html><body><table>\n");
        appendRow(html, "th", header);
        rows.forEach(row -> appendRow(html, "td", row));
        return html.append("</table></body></html>").toString();
    }

    private static void appendRow(StringBuilder html, String tag, String[] cells) {
        html.append("<tr>");
        for (String cell : cells) {
            html.append('<').append(tag).append('>').append(escape(cell)).append("</").append(tag).append('>');
        }
        html.append("</tr>\n");
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    @NotNull String text() {
        return text;
    }

    @NotNull String html() {
        return html;
    }

    @Override
    public DataFlavor[] getTransferDataFlavors() {
        return FLAVORS.clone();
    }

    @Override
    public boolean isDataFlavorSupported(DataFlavor flavor) {
        return DataFlavor.stringFlavor.equals(flavor) || DataFlavor.allHtmlFlavor.equals(flavor);
    }

    @Override
    public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
        if (DataFlavor.stringFlavor.equals(flavor)) {
            return text;
        }
        if (DataFlavor.allHtmlFlavor.equals(flavor)) {
            return html;
        }
        throw new UnsupportedFlavorException(flavor);
    }

    /** The Copy of the platform (Ctrl+C, Cmd+C, Edit | Copy) on a table with selected rows */
    static final class Provider implements CopyProvider {
        private final NavigatableTable table;

        Provider(@NotNull NavigatableTable table) {
            this.table = table;
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public void performCopy(@NotNull DataContext dataContext) {
            copy(table);
        }

        @Override
        public boolean isCopyEnabled(@NotNull DataContext dataContext) {
            return table.getSelectedRowCount() > 0;
        }

        @Override
        public boolean isCopyVisible(@NotNull DataContext dataContext) {
            return true;
        }
    }

    /** Puts the selected rows of the table in the clipboard; does nothing without a selection */
    static void copy(@NotNull NavigatableTable table) {
        if (table.getSelectedRowCount() > 0) {
            CopyPasteManager.getInstance().setContents(of(table));
        }
    }
}
