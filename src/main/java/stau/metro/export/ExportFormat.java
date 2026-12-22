package stau.metro.export;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptances;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;

import java.util.Arrays;

/// The formats the results can be exported to, told apart by the extension of the file.
public enum ExportFormat {

    CSV("csv", "CSV"),
    XML("xml", "XML"),
    HTML("html", "HTML"),
    JSON("json", "JSON"),
    /// The hot spots as a SARIF 2.1.0 log, for GitHub code scanning and the SARIF viewers.
    SARIF("sarif", "SARIF"),
    /// The hot spots as external issues of SonarQube. A JSON file too: `.sonar.json`, or a `.json` file for which the
    /// export dialog is told so.
    SONAR("sonar.json", "JSON"),
    /// The hot spots as a report of GitLab Code Quality. A JSON file too, as the SonarQube issues: `.codequality.json`,
    /// or a `.json` file for which the export dialog is told so.
    CODE_QUALITY("codequality.json", "JSON");

    private final @NonNls @NotNull String extension;
    private final @NonNls @NotNull String fileType;

    ExportFormat(@NonNls @NotNull String extension, @NonNls @NotNull String fileType) {
        this.extension = extension;
        this.fileType = fileType;
    }

    /// The extension of the files of the format, without the dot; `sonar.json` and `codequality.json` have two parts.
    public @NonNls @NotNull String extension() {
        return extension;
    }

    /// The name of the type of the files, for the title of the export dialog: `JSON` for the SonarQube and the GitLab
    /// issues too.
    public @NonNls @NotNull String fileType() {
        return fileType;
    }

    /// Whether the format writes only the hot spots, as issues placed in the files of the elements, with nothing to
    /// choose about the tables.
    public boolean isIssues() {
        return this == SARIF || this == SONAR || this == CODE_QUALITY;
    }

    /// Whether the file is JSON, so that the export dialog offers the JSON layouts.
    public boolean isJson() {
        return this == JSON || this == SONAR || this == CODE_QUALITY;
    }

    /// @return the format the extension of the file names, without regard to case, the longest extension first
    /// (`.sonar.json` before `.json`); CSV for any other
    public static @NotNull ExportFormat of(@NotNull String fileName) {
        ExportFormat found = CSV;
        int longest = 0;
        for (ExportFormat format : values()) {
            if (format.extension.length() > longest && format.isExtensionOf(fileName)) {
                found = format;
                longest = format.extension.length();
            }
        }
        return found;
    }

    /// @return the file name with the extension of a supported format; CSV when it has none
    public static @NotNull String withExtension(@NotNull String fileName) {
        return hasExtension(fileName) ? fileName : fileName + '.' + CSV.extension;
    }

    /// @return whether the file name has the extension of a supported format, without regard to case
    public static boolean hasExtension(@NotNull String fileName) {
        for (ExportFormat format : values()) {
            if (format.isExtensionOf(fileName)) {
                return true;
            }
        }
        return false;
    }

    /// The extensions for the filter of the save dialog, which looks at the last one only: `json` for `.sonar.json`.
    public static @NonNls String @NotNull [] filterExtensions() {
        return Arrays.stream(values())
                .map(format -> StringUtil.substringAfterLast("." + format.extension, "."))
                .distinct()
                .toArray(String[]::new);
    }

    private boolean isExtensionOf(@NotNull String fileName) {
        return StringUtil.endsWithIgnoreCase(fileName, '.' + extension);
    }

    /// The exporter of the format.
    ///
    /// @param run        for [ExportContent#SHOWN_ROWS], the run without the rows the tables hide
    /// @param profile    the profile the run was calculated with
    /// @param content    what to write, which the issue formats ignore: they write the hot spots
    /// @param csvOptions  the choices of a CSV export, which the other formats ignore
    /// @param acceptances the acceptances of the project: the Summary and the issue formats leave their values out
    /// @param locator     where the elements of the run are declared, which only the issue formats need
    public @NotNull Exporter exporter(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                                      @NotNull ExportContent content, @NotNull CsvOptions csvOptions,
                                      @NotNull Acceptances acceptances, @NotNull SourceLocator locator) {
        return exporter(run, profile, content, csvOptions, acceptances, locator, ChangeFrequency.NONE);
    }

    /// As above, with how often the hot spots change.
    ///
    /// @param frequency   the commits that changed the files of the hot spots, for the Summary of the JSON and the HTML;
    ///                    the other formats have no place for them
    public @NotNull Exporter exporter(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                                      @NotNull ExportContent content, @NotNull CsvOptions csvOptions,
                                      @NotNull Acceptances acceptances, @NotNull SourceLocator locator,
                                      @NotNull ChangeFrequency frequency) {
        return switch (this) {
            case CSV -> new CSVExporter(run, csvOptions, content, profile, acceptances);
            case XML -> new XMLExporter(run, content, profile, acceptances);
            case HTML -> new HtmlExporter(run, profile, content, acceptances, frequency);
            case JSON -> new JsonExporter(run, profile, content, acceptances, frequency);
            case SARIF -> new SarifExporter(run, profile, acceptances, locator);
            case SONAR -> new SonarIssuesExporter(run, profile, acceptances, locator);
            case CODE_QUALITY -> new GitLabCodeQualityExporter(run, profile, acceptances, locator);
        };
    }
}
