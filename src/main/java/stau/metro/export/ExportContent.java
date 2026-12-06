package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptances;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;

/// What of a run an export writes. The exporters write the tables of the run they are given, which the caller filters
/// to the rows the tables show for [#SHOWN_ROWS]; this tells them which parts to write: the tables, the Summary with
/// the hot spots, or both (HTML and JSON have a place for both; CSV and XML write the tables, or the hot spots).
public enum ExportContent {

    /// Everything: the tables of every level and, in the formats that have a place for it (HTML and JSON), the
    /// Summary. CSV and XML write the tables only, as they always did.
    ALL("all"),

    /// Only the rows of the tables, as the tables show them with their filter ("only the rows that exceed a
    /// threshold"). The run given to the exporter has already lost the rows the tables hide.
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

    /// The run to give the exporter for this content: the rows the tables show, for [#SHOWN_ROWS] while the tables
    /// show only the rows beyond a threshold; the whole run otherwise (the Summary looks at the whole run).
    ///
    /// @param profile      the profile of the run; every metric of the run must be in it
    /// @param snapshot     the run the tables are compared with, which also keeps the rows with a warning in it, or `null`
    /// @param onlyWarnings whether the tables show only the rows that exceed a threshold
    public @NotNull MetricsRun runToExport(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                                           @Nullable MetricsRun snapshot, boolean onlyWarnings) {
        return runToExport(run, profile, snapshot, onlyWarnings, Acceptances.NONE);
    }

    /// The run to give the exporter for this content, as the method without acceptances gives it, for tables that also
    /// hide the rows whose every warning an acceptance covers.
    ///
    /// @param hidden the acceptances whose values the tables hide: those of the project, or none while the tables show
    ///               what is accepted
    public @NotNull MetricsRun runToExport(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                                           @Nullable MetricsRun snapshot, boolean onlyWarnings,
                                           @NotNull Acceptances hidden) {
        return this == SHOWN_ROWS && onlyWarnings ? run.filterRowsWithoutWarnings(profile, snapshot, hidden) : run;
    }

    /// Whether the export has the tables of the levels.
    public boolean hasTables() {
        return this != SUMMARY;
    }
}
