package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.MetricLevel;
import stau.metro.run.MetricsRun;

import java.util.Collection;
import java.util.Map;

/// What of a run an export writes. The exporters write the tables of the run they are given, which the caller filters
/// to the rows the tables show for [#SHOWN_ROWS]; this tells them which parts to write: the tables, the Summary with
/// the hot spots, or both (HTML and JSON have a place for both; CSV and XML write the tables, or the hot spots).
public enum ExportContent {

    /// Everything: the tables of every level and, in the formats that have a place for it (HTML and JSON), the
    /// Summary. CSV and XML write the tables only, as they always did.
    ALL("all"),

    /// Only the rows of the tables, as the tables show them with their filters ("only the rows that exceed a
    /// threshold", the accepted hot spots and the name filter of each table). The run given to the exporter has
    /// already lost the rows the tables hide.
    SHOWN_ROWS("shown-rows"),

    /// Only the Summary: the hot spots, the elements that go beyond a threshold, worst first. No tables.
    SUMMARY("summary");

    private final @NonNls @NotNull String exportName;

    ExportContent(@NonNls @NotNull String exportName) {
        this.exportName = exportName;
    }

    /// The name in the files (the `content` of a JSON export, an attribute of the XML one): `all`, `shown-rows` or
    /// `summary`. It is a format, so it is never translated.
    public @NonNls @NotNull String exportName() {
        return exportName;
    }

    /// The run to give the exporter for this content: for [#SHOWN_ROWS] the rows the tables show, whatever hides the
    /// others (the filter of the rows that exceed a threshold, the accepted hot spots, the filter by name); the
    /// whole run otherwise (the Summary looks at the whole run).
    ///
    /// @param shownRows the elements each table shows now, in its level
    public @NotNull MetricsRun runToExport(@NotNull MetricsRun run,
                                           @NotNull Map<MetricLevel, ? extends Collection<String>> shownRows) {
        return this == SHOWN_ROWS ? run.withRows(shownRows) : run;
    }

    /// Whether the export has the tables of the levels.
    public boolean hasTables() {
        return this != SUMMARY;
    }
}
