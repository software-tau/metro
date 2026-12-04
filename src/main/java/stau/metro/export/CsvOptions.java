package stau.metro.export;

import org.jetbrains.annotations.NotNull;

/// The choices for a CSV export.
///
/// @param separator the character between fields
/// @param bom       whether the file starts with a byte order mark (U+FEFF, which UTF-8 writes as EF BB BF), the sign
///                  Excel needs to read the file as UTF-8 and not in the code page of the system
/// @param metricIds whether each table has a second header line with the stable identifier of each metric, under the
///                  line with the abbreviations
public record CsvOptions(@NotNull CsvSeparator separator, boolean bom, boolean metricIds) {

    /// A comma and no mark, as the exports were before the options, and the line of identifiers, which adds a line
    /// under the header and leaves the first one as it was.
    public static final CsvOptions DEFAULT = new CsvOptions(CsvSeparator.COMMA, false, true);
}
