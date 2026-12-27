package stau.metro.ui.file;

import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.changes.SourceNames;
import stau.metro.editor.FileMetrics;
import stau.metro.newcode.NewCode;

/// What there is to show of the file of the selected editor ([LiveFile]).
///
/// @param file    the file; `null` only without an editor
/// @param metrics its elements and their values, for a file that is [Kind#MEASURED]; `null` for the others
/// @param inRuns  whether a run of the project measures the file too: not one outside its sources, nor generated code
///                unless the options include it
/// @param newCode what is new in the file, when the metrics are only those of the new code; `null` when they are of all
record FileState(@NotNull Kind kind, @Nullable VirtualFile file, @Nullable FileMetrics metrics, boolean inRuns,
                 @Nullable NewElements newCode) {

    /// No file is open.
    static final FileState NO_EDITOR = new FileState(Kind.NO_EDITOR, null, null, false, null);

    enum Kind {
        NO_EDITOR,
        /// Neither Java nor Kotlin.
        OTHER_LANGUAGE,
        /// A Kotlin file while the Kotlin plugin is disabled.
        KOTLIN_DISABLED,
        /// The code that the IDE makes up for a class file.
        COMPILED,
        /// The IDE does not read the code of a file this large.
        TOO_LARGE,
        /// In the list of code that the project excludes from its metrics.
        EXCLUDED,
        /// A Java or Kotlin file that the measurement options do not include, such as a script.
        LEFT_OUT,
        /// Its values wait for the indexes.
        INDEXING,
        /// Its values are on their way.
        MEASURING,
        MEASURED
    }

    /// A file without values.
    static @NotNull FileState of(@NotNull Kind kind, @NotNull VirtualFile file) {
        return new FileState(kind, file, null, false, null);
    }

    static @NotNull FileState measured(@NotNull VirtualFile file, @NotNull FileMetrics metrics, boolean inRuns) {
        return new FileState(Kind.MEASURED, file, metrics, inRuns, null);
    }

    /// A file whose elements are only shown if they are new.
    static @NotNull FileState onlyNew(@NotNull VirtualFile file, @NotNull FileMetrics metrics, boolean inRuns,
                                      @NotNull NewCode.InFile code) {
        final FileMetrics shown = metrics.only(element -> element.code().stream().anyMatch(code::includes));
        return new FileState(Kind.MEASURED, file, shown, inRuns, new NewElements(code, metrics.elements().size()));
    }

    /// Whether the file has some element with values, though it may not be shown as it is not new.
    boolean hasElements() {
        return metrics != null && (newCode == null ? !metrics.elements().isEmpty() : newCode.all() > 0);
    }

    /// The new code of a file.
    ///
    /// @param all how many elements the file has, new or not
    record NewElements(@NotNull NewCode.InFile code, int all) {
    }

    /// Whether the file has values, or will have them.
    boolean isOfSource() {
        return kind == Kind.MEASURED
                || (kind == Kind.MEASURING || kind == Kind.INDEXING) && file != null && isSourceName(file);
    }

    /// Whether the name of the file is that of a Java or Kotlin source.
    static boolean isSourceName(@NotNull VirtualFile file) {
        return SourceNames.contains(file.getName());
    }

    static boolean isKotlinName(@NotNull VirtualFile file) {
        return SourceNames.isKotlin(file.getName());
    }
}
