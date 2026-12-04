package stau.metro.export;

/// The character that separates the fields of a CSV export. Spreadsheets with a regional setting whose list separator
/// is a semicolon expect it; a tab gives a text that spreadsheets and scripts split alike.
public enum CsvSeparator {

    COMMA(','),
    SEMICOLON(';'),
    TAB('\t');

    private final char character;

    CsvSeparator(final char character) {
        this.character = character;
    }

    public char character() {
        return character;
    }
}
