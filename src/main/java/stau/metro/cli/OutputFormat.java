package stau.metro.cli;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptances;
import stau.metro.export.CSVExporter;
import stau.metro.export.ExportContent;
import stau.metro.export.FileLinks;
import stau.metro.export.GitLabCodeQualityExporter;
import stau.metro.export.HtmlExporter;
import stau.metro.export.JsonExporter;
import stau.metro.export.MarkdownSummaryExporter;
import stau.metro.export.SarifExporter;
import stau.metro.export.SonarIssuesExporter;
import stau.metro.export.SourceLocator;
import stau.metro.export.XMLExporter;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.SnapshotFile;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/// The files the headless command writes: the exports of the results tool window and the snapshot, each with the name
/// that `--format` takes and the extensions that tell it from the file name.
public enum OutputFormat {

    /// The CSV export, with the default options: a comma, no byte order mark, and the line of metric ids.
    CSV("csv", List.of("csv")),
    XML("xml", List.of("xml")),
    /// The JSON export of the IDE with everything (`docs/json-export.md`): the tables of every level and the Summary.
    JSON("json", List.of("json")),
    /// The self-contained HTML report, colored by the thresholds of the profile.
    HTML("html", List.of("html", "htm")),
    /// The hot spots as a SARIF 2.1.0 log, for GitHub code scanning, with the files relative to the project directory.
    SARIF("sarif", List.of("sarif")),
    /// The hot spots as SonarQube external issues (`sonar.externalIssuesReportPaths`), with the files relative to the
    /// project directory.
    SONAR("sonar", List.of("sonar.json")),
    /// The hot spots as a report of GitLab Code Quality (`artifacts:reports:codequality`), with the files relative to
    /// the root of the repository.
    CODE_QUALITY("codequality", List.of("codequality.json")),
    /// A snapshot (`.met`), which a later run takes with `--compare-with`.
    SNAPSHOT("snapshot", List.of("met")),
    /// A summary in Markdown of what the command reports, for the summary of a CI job or a comment on a pull request.
    MARKDOWN("markdown", List.of("md", "markdown"));

    private final @NonNls String formatName;
    private final List<String> extensions;

    OutputFormat(@NonNls String formatName, List<String> extensions) {
        this.formatName = formatName;
        this.extensions = extensions;
    }

    /// The value of `--format` for this format.
    public @NotNull @NonNls String formatName() {
        return formatName;
    }

    /// @return the format with this name, in any case, or `null`
    public static @Nullable OutputFormat named(@NotNull String name) {
        for (OutputFormat format : values()) {
            if (format.formatName.equalsIgnoreCase(name)) {
                return format;
            }
        }
        return null;
    }

    /// @return the format that the extension of the file name tells, in any case, or `null`. An extension may have two
    /// parts (`.sonar.json`); a dot in a directory name is not one.
    public static @Nullable OutputFormat forFileName(@NotNull String fileName) {
        final String name = fileName.substring(Math.max(fileName.lastIndexOf('/'), fileName.lastIndexOf('\\')) + 1)
                .toLowerCase(Locale.ROOT);
        OutputFormat found = null;
        int longest = 0;
        // the longest extension that matches: .sonar.json is not taken for a plain .json
        for (OutputFormat format : values()) {
            for (String extension : format.extensions) {
                if (extension.length() > longest && name.endsWith("." + extension)) {
                    found = format;
                    longest = extension.length();
                }
            }
        }
        return found;
    }

    /// Writes the run to the file, through a temporary file beside it, as the export and snapshot actions do.
    ///
    /// @param judged  the run with its profile, whose thresholds colour the HTML report and tell the hot spots, and
    ///                the acceptances of the project: the Summary of the HTML report and the JSON export, SARIF,
    ///                SonarQube and GitLab leave their values out, as the report of the command does not count them
    /// @param locator where the elements of the run are declared, for SARIF, SonarQube, GitLab and the Markdown summary
    /// @param links where the files of the Markdown summary link to, the commit measured, or `null` to write them as
    ///              plain text
    public void write(@NotNull JudgedRun judged, @NotNull SourceLocator locator, @Nullable FileLinks links,
                      @NotNull Path file) throws IOException {
        final String fileName = file.toString();
        final MetricsRun run = judged.run();
        final MetricsProfile profile = judged.profile();
        final Acceptances acceptances = judged.acceptances();
        switch (this) {
            case CSV -> new CSVExporter(run).export(fileName);
            case XML -> new XMLExporter(run).export(fileName);
            case JSON -> new JsonExporter(run, profile, ExportContent.ALL, acceptances).export(fileName);
            case HTML -> new HtmlExporter(run, profile, ExportContent.ALL, acceptances).export(fileName);
            case SARIF -> new SarifExporter(run, profile, acceptances, locator).export(fileName);
            case SONAR -> new SonarIssuesExporter(run, profile, acceptances, locator).export(fileName);
            case CODE_QUALITY ->
                    new GitLabCodeQualityExporter(run, profile, acceptances, locator).export(fileName);
            case SNAPSHOT -> SnapshotFile.write(run, fileName);
            case MARKDOWN -> new MarkdownSummaryExporter(run, judged.baseline(), judged.origin(), judged.report(),
                    judged.gate(), locator, links).export(fileName);
        }
    }
}
