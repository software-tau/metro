package stau.metro.export;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;

/// The formats the results can be exported to, told apart by the extension of the file.
public enum ExportFormat {

    CSV("csv"),
    XML("xml"),
    HTML("html"),
    JSON("json");

    private final @NonNls @NotNull String extension;

    ExportFormat(@NonNls @NotNull String extension) {
        this.extension = extension;
    }

    /// The extension of the files of the format, without the dot.
    public @NonNls @NotNull String extension() {
        return extension;
    }

    /// @return the format the extension of the file names, without regard to case; CSV for any other
    public static @NotNull ExportFormat of(@NotNull String fileName) {
        for (ExportFormat format : values()) {
            if (format != CSV && format.isExtensionOf(fileName)) {
                return format;
            }
        }
        return CSV;
    }

    /// @return the file name with the extension of a supported format; CSV when it has none
    public static @NotNull String withExtension(@NotNull String fileName) {
        for (ExportFormat format : values()) {
            if (format.isExtensionOf(fileName)) {
                return fileName;
            }
        }
        return fileName + '.' + CSV.extension;
    }

    private boolean isExtensionOf(@NotNull String fileName) {
        return StringUtil.endsWithIgnoreCase(fileName, '.' + extension);
    }

    /// The exporter of the format.
    ///
    /// @param run        for [ExportContent#SHOWN_ROWS], the run without the rows the tables hide
    /// @param profile    the profile the run was calculated with
    /// @param csvOptions the choices of a CSV export, which the other formats ignore
    public @NotNull Exporter exporter(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                                      @NotNull ExportContent content, @NotNull CsvOptions csvOptions) {
        return switch (this) {
            case CSV -> new CSVExporter(run, csvOptions, content, profile);
            case XML -> new XMLExporter(run, content, profile);
            case HTML -> new HtmlExporter(run, profile, content);
            case JSON -> new JsonExporter(run, profile, content);
        };
    }
}
