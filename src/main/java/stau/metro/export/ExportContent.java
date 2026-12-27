package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.MetricLevel;
import stau.metro.run.MetricsRun;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/// What of a run an export writes. The exporters write the tables of the run they are given, which the caller filters
/// to the rows the tables show for [#SHOWN_ROWS]; this tells them which parts to write: the tables, the Summary with
/// the hot spots, or both (HTML and JSON have a place for both; CSV and XML write the tables, or the hot spots).
public enum ExportContent {

    /// Everything: the tables of every level and, in the formats that have a place for it (HTML and JSON), the
    /// Summary. CSV and XML write the tables only, as they always did.
    ALL("all"),

    /// Only the rows of the tables, as the tables show them with their filters ("only the rows that exceed a
    /// threshold", the accepted hot spots and the name filter of each table). The run given to the exporter has already
    /// lost the other rows.
    SHOWN_ROWS("shown-rows"),

    /// The same from the Summary with a filter: only the rows of the hot spots it shows. It is the same choice for the
    /// user and the same name in the files; the HTML says which rows they are.
    SHOWN_HOT_SPOTS("shown-rows"),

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

    /// The run to give the exporter for this content: for the rows shown, those of the tables, whatever hides the
    /// others (the filter of the rows that exceed a threshold, the accepted hot spots, the filter by name); the
    /// whole run otherwise (the Summary looks at the whole run).
    ///
    /// @param shownRows the elements each table shows now, in its level
    public @NotNull MetricsRun runToExport(@NotNull MetricsRun run,
                                           @NotNull Map<MetricLevel, ? extends Collection<String>> shownRows) {
        return isOfShownRows() ? run.withRows(shownRows) : run;
    }

    /// What the user chooses from: the rows shown are one choice, whatever shows them.
    public static @NotNull List<ExportContent> offered() {
        return List.of(ALL, SHOWN_ROWS, SUMMARY);
    }

    /// Whether the export has only the rows shown, whatever shows them: what is of the whole run is not in it.
    public boolean isOfShownRows() {
        return this == SHOWN_ROWS || this == SHOWN_HOT_SPOTS;
    }

    /// Whether the export has the tables of the levels.
    public boolean hasTables() {
        return this != SUMMARY;
    }
}
